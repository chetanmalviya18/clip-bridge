package com.clipbridge.agent.ws;

import com.clipbridge.agent.client.dto.ClipPushMessage;
import com.clipbridge.agent.config.AgentCredentials;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import lombok.extern.slf4j.Slf4j;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Lightweight JDK 21 WebSocket + STOMP 1.2 client with 20s heartbeats and bounded reconnect backoff.
 */
@Slf4j
public class StompWebSocketClient {

    private static final long HEARTBEAT_INTERVAL_MS = 20_000L;
    private static final long MAX_BACKOFF_SECONDS = 30L;
    private static final String CLIPS_DESTINATION = "/user/queue/clips";
    private static final String UPDATES_DESTINATION = "/user/queue/updates";
    private static final String HEARTBEAT_DESTINATION = "/app/device.heartbeat";

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final Supplier<AgentCredentials> credentialsSupplier;
    private final Consumer<ClipPushMessage> onClipReceived;
    private final Consumer<Boolean> onConnectionStateChanged;
    private final Runnable onAuthRevoked;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicInteger reconnectAttempt = new AtomicInteger(0);
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "clipbridge-stomp-ws");
        thread.setDaemon(true);
        return thread;
    });

    private volatile WebSocket activeSocket;
    private volatile ScheduledFuture<?> heartbeatTask;

    public StompWebSocketClient(
            Supplier<AgentCredentials> credentialsSupplier,
            Consumer<ClipPushMessage> onClipReceived,
            Consumer<Boolean> onConnectionStateChanged,
            Runnable onAuthRevoked
    ) {
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        this.objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        this.credentialsSupplier = credentialsSupplier;
        this.onClipReceived = onClipReceived != null ? onClipReceived : msg -> {};
        this.onConnectionStateChanged = onConnectionStateChanged != null ? onConnectionStateChanged : connected -> {};
        this.onAuthRevoked = onAuthRevoked != null ? onAuthRevoked : () -> {};
    }

    public void start() {
        if (running.compareAndSet(false, true)) {
            reconnectAttempt.set(0);
            scheduler.execute(this::connectNow);
        }
    }

    public void stop() {
        running.set(false);
        cancelHeartbeat();
        WebSocket socket = activeSocket;
        activeSocket = null;
        if (socket != null) {
            try {
                socket.sendText(StompFrameCodec.encodeDisconnect(), true);
                socket.sendClose(WebSocket.NORMAL_CLOSURE, "Agent shutdown");
            } catch (Exception ignored) {
                socket.abort();
            }
        }
        onConnectionStateChanged.accept(false);
    }

    public void shutdownScheduler() {
        stop();
        scheduler.shutdownNow();
    }

    private void connectNow() {
        if (!running.get()) {
            return;
        }
        AgentCredentials creds = credentialsSupplier.get();
        if (creds == null || !creds.isPaired()) {
            onConnectionStateChanged.accept(false);
            return;
        }

        URI wsUri = toWebSocketUri(creds.serverUrl());
        log.info("Connecting STOMP WebSocket to {}", wsUri);

        httpClient.newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .buildAsync(wsUri, new StompSocketListener(wsUri.getHost(), creds.deviceToken()))
                .whenComplete((socket, err) -> {
                    if (err != null) {
                        log.warn("STOMP WebSocket handshake failed: {}", rootMessage(err));
                        if (looksLikeAuthFailure(rootMessage(err))) {
                            handleAuthRevoked();
                        } else {
                            scheduleReconnect();
                        }
                        return;
                    }
                    activeSocket = socket;
                });
    }

    private void startHeartbeat(WebSocket socket) {
        cancelHeartbeat();
        heartbeatTask = scheduler.scheduleAtFixedRate(() -> {
            if (!running.get() || activeSocket != socket) {
                return;
            }
            try {
                socket.sendText(StompFrameCodec.encodeSendJson(HEARTBEAT_DESTINATION, "{}"), true);
            } catch (Exception ex) {
                log.debug("Failed to send STOMP heartbeat: {}", ex.getMessage());
            }
        }, HEARTBEAT_INTERVAL_MS, HEARTBEAT_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    private void cancelHeartbeat() {
        ScheduledFuture<?> task = heartbeatTask;
        heartbeatTask = null;
        if (task != null) {
            task.cancel(false);
        }
    }

    private void scheduleReconnect() {
        cancelHeartbeat();
        onConnectionStateChanged.accept(false);
        if (!running.get()) {
            return;
        }
        int attempt = reconnectAttempt.getAndIncrement();
        long delaySeconds = Math.min(MAX_BACKOFF_SECONDS, 2L * (1L << Math.min(attempt, 4)));
        log.info("Reconnecting STOMP WebSocket in {}s...", delaySeconds);
        scheduler.schedule(this::connectNow, delaySeconds, TimeUnit.SECONDS);
    }

    private void handleAuthRevoked() {
        running.set(false);
        cancelHeartbeat();
        onConnectionStateChanged.accept(false);
        onAuthRevoked.run();
    }

    static URI toWebSocketUri(String serverUrl) {
        URI httpUri = URI.create(serverUrl.trim());
        String scheme = "https".equalsIgnoreCase(httpUri.getScheme()) ? "wss" : "ws";
        int port = httpUri.getPort();
        String authority = port > 0 ? httpUri.getHost() + ":" + port : httpUri.getHost();
        return URI.create(scheme + "://" + authority + "/ws-clip");
    }

    private boolean looksLikeAuthFailure(String msg) {
        if (msg == null) {
            return false;
        }
        String lower = msg.toLowerCase(Locale.ROOT);
        return lower.contains("401") || lower.contains("unauthorized") || lower.contains("revoked");
    }

    private String rootMessage(Throwable throwable) {
        Throwable cur = throwable;
        while (cur.getCause() != null) {
            cur = cur.getCause();
        }
        return cur.getMessage() != null ? cur.getMessage() : cur.getClass().getSimpleName();
    }

    private final class StompSocketListener implements WebSocket.Listener {

        private final String host;
        private final String bearerToken;
        private final StringBuilder wsFragmentBuffer = new StringBuilder();
        private final StringBuilder stompStreamBuffer = new StringBuilder();

        private StompSocketListener(String host, String bearerToken) {
            this.host = host;
            this.bearerToken = bearerToken;
        }

        @Override
        public void onOpen(WebSocket webSocket) {
            WebSocket.Listener.super.onOpen(webSocket);
            webSocket.sendText(StompFrameCodec.encodeConnect(host, bearerToken, HEARTBEAT_INTERVAL_MS), true);
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            wsFragmentBuffer.append(data);
            if (last) {
                stompStreamBuffer.append(wsFragmentBuffer);
                wsFragmentBuffer.setLength(0);
                List<StompFrameCodec.StompFrame> frames = StompFrameCodec.drainFrames(stompStreamBuffer);
                for (StompFrameCodec.StompFrame frame : frames) {
                    handleFrame(webSocket, frame);
                }
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            log.info("STOMP WebSocket closed status={} reason={}", statusCode, reason);
            if (activeSocket == webSocket) {
                activeSocket = null;
                if (running.get()) {
                    scheduleReconnect();
                }
            }
            return WebSocket.Listener.super.onClose(webSocket, statusCode, reason);
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            String message = rootMessage(error);
            log.warn("STOMP WebSocket error: {}", message);
            if (activeSocket == webSocket) {
                activeSocket = null;
                if (looksLikeAuthFailure(message)) {
                    handleAuthRevoked();
                } else if (running.get()) {
                    scheduleReconnect();
                }
            }
        }

        private void handleFrame(WebSocket webSocket, StompFrameCodec.StompFrame frame) {
            switch (frame.command()) {
                case "CONNECTED" -> {
                    reconnectAttempt.set(0);
                    webSocket.sendText(StompFrameCodec.encodeSubscribe("sub-clips", CLIPS_DESTINATION), true);
                    webSocket.sendText(StompFrameCodec.encodeSubscribe("sub-updates", UPDATES_DESTINATION), true);
                    startHeartbeat(webSocket);
                    onConnectionStateChanged.accept(true);
                    log.info("STOMP WebSocket connected and subscribed to live clip queues");
                }
                case "MESSAGE" -> {
                    String destination = frame.headers().getOrDefault("destination", "");
                    if (destination.endsWith("/queue/clips") && frame.body() != null && !frame.body().isBlank()) {
                        try {
                            ClipPushMessage clip = objectMapper.readValue(frame.body(), ClipPushMessage.class);
                            onClipReceived.accept(clip);
                        } catch (Exception ex) {
                            log.warn("Failed to deserialize incoming STOMP clip payload: {}", ex.getMessage());
                        }
                    }
                }
                case "ERROR" -> {
                    String errMsg = frame.headers().getOrDefault("message", frame.body());
                    log.error("Received STOMP ERROR frame: {}", errMsg);
                    if (looksLikeAuthFailure(errMsg)) {
                        handleAuthRevoked();
                    }
                }
                default -> log.debug("Ignoring STOMP frame {}", frame.command());
            }
        }
    }
}
