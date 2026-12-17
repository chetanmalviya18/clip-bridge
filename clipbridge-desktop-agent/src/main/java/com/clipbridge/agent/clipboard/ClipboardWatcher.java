package com.clipbridge.agent.clipboard;

import com.clipbridge.agent.client.ApiClientException;
import com.clipbridge.agent.client.SyncApiClient;
import com.clipbridge.agent.config.AgentConfig;
import com.clipbridge.agent.config.AgentCredentials;
import lombok.extern.slf4j.Slf4j;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Polls the OS clipboard every 350ms, filters sensitive credentials locally, and prevents remote echo loops.
 */
@Slf4j
public class ClipboardWatcher implements Runnable {

    private final AgentConfig config;
    private final Supplier<AgentCredentials> credentialsSupplier;
    private final ClipboardGateway clipboardGateway;
    private final SyncApiClient apiClient;
    private final Consumer<String> warningNotifier;
    private final Runnable onAuthRevoked;
    private final Clock clock;
    private final Runnable onTimedPauseExpired;

    private final AtomicBoolean paused = new AtomicBoolean(false);
    private volatile Instant pauseUntil;
    private volatile String lastLocalHash;
    private volatile String lastRemoteHash;
    private ScheduledExecutorService executor;

    public ClipboardWatcher(
            AgentConfig config,
            Supplier<AgentCredentials> credentialsSupplier,
            ClipboardGateway clipboardGateway,
            SyncApiClient apiClient,
            Consumer<String> warningNotifier,
            Runnable onAuthRevoked
    ) {
        this(
                config,
                credentialsSupplier,
                clipboardGateway,
                apiClient,
                warningNotifier,
                onAuthRevoked,
                Clock.systemDefaultZone(),
                null
        );
    }

    public ClipboardWatcher(
            AgentConfig config,
            Supplier<AgentCredentials> credentialsSupplier,
            ClipboardGateway clipboardGateway,
            SyncApiClient apiClient,
            Consumer<String> warningNotifier,
            Runnable onAuthRevoked,
            Clock clock,
            Runnable onTimedPauseExpired
    ) {
        this.config = config;
        this.credentialsSupplier = credentialsSupplier;
        this.clipboardGateway = clipboardGateway;
        this.apiClient = apiClient;
        this.warningNotifier = warningNotifier != null ? warningNotifier : msg -> {};
        this.onAuthRevoked = onAuthRevoked != null ? onAuthRevoked : () -> {};
        this.clock = clock != null ? clock : Clock.systemDefaultZone();
        this.onTimedPauseExpired = onTimedPauseExpired != null ? onTimedPauseExpired : () -> {};
    }

    public synchronized void start() {
        if (executor != null && !executor.isShutdown()) {
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "clipbridge-clipboard-watcher");
            thread.setDaemon(true);
            return thread;
        });
        executor.scheduleWithFixedDelay(this, 0L, config.pollIntervalMs(), TimeUnit.MILLISECONDS);
    }

    public synchronized void stop() {
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    public void setPaused(boolean paused) {
        this.paused.set(paused);
        if (!paused) {
            this.pauseUntil = null;
        }
    }

    public void pauseFor(Duration duration) {
        if (duration == null || duration.isNegative() || duration.isZero()) {
            return;
        }
        this.paused.set(false);
        this.pauseUntil = clock.instant().plus(duration);
    }

    public boolean isTimedPauseActive() {
        Instant deadline = this.pauseUntil;
        return deadline != null && clock.instant().isBefore(deadline);
    }

    public boolean isPaused() {
        return paused.get() || isTimedPauseActive();
    }

    /**
     * Writes an incoming remote clip to the OS clipboard while recording its SHA-256 to prevent echo loops.
     */
    public boolean markRemoteCopied(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        String hash = HashUtil.sha256Utf8(text);
        this.lastRemoteHash = hash;
        boolean written = clipboardGateway.writeText(text);
        if (!written) {
            this.lastRemoteHash = null;
        }
        return written;
    }

    @Override
    public void run() {
        try {
            pollOnce();
        } catch (Exception ex) {
            log.warn("Unexpected clipboard watcher error: {}", ex.getMessage());
        }
    }

    public void pollOnce() {
        Instant deadline = this.pauseUntil;
        if (deadline != null && !clock.instant().isBefore(deadline)) {
            this.pauseUntil = null;
            log.info("Timed privacy pause expired; clipboard auto-sync resumed");
            onTimedPauseExpired.run();
        }
        if (isPaused()) {
            return;
        }

        AgentCredentials credentials = credentialsSupplier.get();
        if (credentials == null || !credentials.isPaired()) {
            return;
        }

        Optional<ClipboardSnapshot> snapshotOpt = clipboardGateway.readCurrent();
        if (snapshotOpt.isEmpty()) {
            return;
        }

        ClipboardSnapshot snapshot = snapshotOpt.get();
        switch (snapshot) {
            case ClipboardSnapshot.TextSnapshot textSnapshot -> handleTextSnapshot(credentials, textSnapshot);
            case ClipboardSnapshot.ImageSnapshot imageSnapshot -> handleImageSnapshot(credentials, imageSnapshot);
        }
    }

    private void handleTextSnapshot(AgentCredentials credentials, ClipboardSnapshot.TextSnapshot snapshot) {
        String text = snapshot.text();
        if (text == null || text.isBlank()) {
            return;
        }

        String currentHash = HashUtil.sha256Bytes(snapshot.utf8Bytes());
        if (checkDedupOrEcho(currentHash)) {
            return;
        }

        if (snapshot.utf8Bytes().length > config.maxTextBytes()) {
            lastLocalHash = currentHash;
            String warning = "Skipped oversized clipboard text (> " + (config.maxTextBytes() / 1024) + " KB)";
            log.warn(warning);
            warningNotifier.accept(warning);
            return;
        }

        Optional<String> sensitiveReason = SensitiveContentFilter.detectSensitiveReason(text);
        if (sensitiveReason.isPresent()) {
            lastLocalHash = currentHash;
            String warning = "Skipped sensitive clipboard item (" + sensitiveReason.get() + ")";
            log.info(warning);
            warningNotifier.accept(warning);
            return;
        }

        String contentType = detectContentType(text);
        try {
            apiClient.pushTextClip(credentials, text, contentType);
            lastLocalHash = currentHash;
        } catch (ApiClientException ex) {
            handleApiException(ex, currentHash);
        } catch (Exception ex) {
            log.warn("Failed to push text clip: {}", ex.getMessage());
        }
    }

    private void handleImageSnapshot(AgentCredentials credentials, ClipboardSnapshot.ImageSnapshot snapshot) {
        byte[] pngBytes = snapshot.pngBytes();
        if (pngBytes == null || pngBytes.length == 0) {
            return;
        }

        String currentHash = HashUtil.sha256Bytes(pngBytes);
        if (checkDedupOrEcho(currentHash)) {
            return;
        }

        if (pngBytes.length > config.maxImageBytes()) {
            lastLocalHash = currentHash;
            String warning = "Skipped oversized screenshot (> " + (config.maxImageBytes() / (1024 * 1024)) + " MB)";
            log.warn(warning);
            warningNotifier.accept(warning);
            return;
        }

        try {
            apiClient.uploadPngClip(credentials, pngBytes);
            lastLocalHash = currentHash;
        } catch (ApiClientException ex) {
            handleApiException(ex, currentHash);
        } catch (Exception ex) {
            log.warn("Failed to upload screenshot clip: {}", ex.getMessage());
        }
    }

    private boolean checkDedupOrEcho(String currentHash) {
        if (currentHash.equals(lastLocalHash)) {
            return true;
        }
        if (currentHash.equals(lastRemoteHash)) {
            lastLocalHash = currentHash;
            lastRemoteHash = null;
            return true;
        }
        lastRemoteHash = null;
        return false;
    }

    private void handleApiException(ApiClientException ex, String currentHash) {
        if (ex.isUnauthorized()) {
            log.error("Device token rejected (401): {}", ex.getMessage());
            onAuthRevoked.run();
            return;
        }
        if (ex.getStatusCode() >= 400 && ex.getStatusCode() < 500) {
            // Avoid retrying rejected payloads every 350ms
            lastLocalHash = currentHash;
        }
        log.warn("Clip sync HTTP {}: {}", ex.getStatusCode(), ex.getMessage());
    }

    static String detectContentType(String text) {
        String trimmed = text.trim();
        if (trimmed.isEmpty() || containsWhitespace(trimmed)) {
            return "TEXT";
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            try {
                URI uri = URI.create(trimmed);
                if (uri.getHost() != null && !uri.getHost().isBlank()) {
                    return "URL";
                }
            } catch (IllegalArgumentException ignored) {
                // Fall back to TEXT
            }
        }
        return "TEXT";
    }

    private static boolean containsWhitespace(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isWhitespace(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }
}
