package com.clipbridge.agent;

import com.clipbridge.agent.client.ApiClientException;
import com.clipbridge.agent.client.SyncApiClient;
import com.clipbridge.agent.client.dto.ClipPushMessage;
import com.clipbridge.agent.client.dto.DeviceResponse;
import com.clipbridge.agent.clipboard.ClipboardGateway;
import com.clipbridge.agent.clipboard.ClipboardWatcher;
import com.clipbridge.agent.clipboard.SystemClipboardGateway;
import com.clipbridge.agent.config.AgentConfig;
import com.clipbridge.agent.config.AgentCredentials;
import com.clipbridge.agent.config.CredentialsStore;
import com.clipbridge.agent.desktop.BrowserOpener;
import com.clipbridge.agent.desktop.TrayController;
import com.clipbridge.agent.pairing.PairingResult;
import com.clipbridge.agent.pairing.PairingService;
import com.clipbridge.agent.ws.StompWebSocketClient;
import lombok.extern.slf4j.Slf4j;

import java.awt.GraphicsEnvironment;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Coordinates desktop pairing, 350ms clipboard watching, STOMP delivery, preferences, and tray UI.
 */
@Slf4j
public class AgentController implements TrayController.Actions {

    private final AgentConfig config;
    private final CredentialsStore credentialsStore;
    private final SyncApiClient apiClient;
    private final PairingService pairingService;
    private final BrowserOpener browserOpener;
    private final TrayController trayController;
    private final ClipboardWatcher clipboardWatcher;
    private final StompWebSocketClient stompClient;

    private final CountDownLatch shutdownLatch = new CountDownLatch(1);
    private final AtomicBoolean wsConnected = new AtomicBoolean(false);
    private volatile AgentCredentials currentCredentials;
    private volatile String currentServerUrl;

    public AgentController(AgentConfig config) {
        this.config = config;
        this.currentServerUrl = config.serverUrl();
        this.credentialsStore = new CredentialsStore(config.credentialsPath());
        this.apiClient = new SyncApiClient();
        this.pairingService = new PairingService(this.apiClient, this.credentialsStore);
        this.browserOpener = new BrowserOpener();
        this.trayController = new TrayController(config, this);
        ClipboardGateway clipboardGateway = new SystemClipboardGateway();
        this.clipboardWatcher = new ClipboardWatcher(
                config,
                () -> currentCredentials,
                clipboardGateway,
                apiClient,
                trayController::notifyWarning,
                this::handleAuthRevoked,
                Clock.systemDefaultZone(),
                this::refreshTrayState
        );
        this.stompClient = new StompWebSocketClient(
                () -> currentCredentials,
                this::handleIncomingClip,
                this::handleWsStateChange,
                this::handleAuthRevoked
        );
    }

    AgentController(
            AgentConfig config,
            CredentialsStore credentialsStore,
            SyncApiClient apiClient,
            BrowserOpener browserOpener,
            TrayController trayController,
            ClipboardWatcher clipboardWatcher,
            StompWebSocketClient stompClient
    ) {
        this.config = config;
        this.currentServerUrl = config.serverUrl();
        this.credentialsStore = credentialsStore;
        this.apiClient = apiClient;
        this.pairingService = new PairingService(apiClient, credentialsStore);
        this.browserOpener = browserOpener;
        this.trayController = trayController;
        this.clipboardWatcher = clipboardWatcher;
        this.stompClient = stompClient;
    }

    public void start() throws IOException {
        String deviceUuid = credentialsStore.ensureDeviceUuid(currentServerUrl, config.deviceName());
        AgentCredentials loaded = credentialsStore.load()
                .orElse(new AgentCredentials(
                        deviceUuid, null, config.deviceName(), null, currentServerUrl, true, false, config.webUrl()
                ));
        currentCredentials = loaded.withUrls(currentServerUrl, config.webUrl());

        boolean trayInstalled = trayController.initialize();
        refreshTrayState();

        boolean guiAvailable = !config.headless() && !GraphicsEnvironment.isHeadless();
        if (config.pairingCode() != null && !config.pairingCode().isBlank()) {
            pairSynchronously(config.pairingCode().trim());
        } else if (!currentCredentials.isPaired()) {
            if (guiAvailable) {
                trayController.showPairingWindow(currentServerUrl);
            } else if (!trayInstalled) {
                promptCliPairingIfAvailable();
            }
        }

        if (currentCredentials != null && currentCredentials.isPaired()) {
            activatePairedSync();
        } else {
            log.info("Desktop agent awaiting pairing (use pairing window, Tray -> Pair Device..., or --pair=<6-digit-code>)");
        }
    }

    public void awaitShutdown() throws InterruptedException {
        shutdownLatch.await();
    }

    public void shutdown() {
        log.info("Shutting down ClipBridge Desktop Agent...");
        clipboardWatcher.stop();
        stompClient.shutdownScheduler();
        trayController.dispose();
        shutdownLatch.countDown();
    }

    void handleIncomingClip(ClipPushMessage clip) {
        AgentCredentials creds = currentCredentials;
        if (clip == null || creds == null || !creds.isPaired()) {
            return;
        }
        if (creds.deviceUuid().equals(clip.sourceDeviceUuid())) {
            return;
        }

        boolean copied = false;
        if (creds.autoCopyEnabled()
                && !"IMAGE".equalsIgnoreCase(clip.contentType())
                && clip.rawContent() != null
                && !clip.rawContent().isBlank()) {
            copied = clipboardWatcher.markRemoteCopied(clip.rawContent());
        }

        boolean opened = false;
        if (creds.autoOpenUrls() && "URL".equalsIgnoreCase(clip.contentType())) {
            opened = browserOpener.openUrl(clip.rawContent());
        }

        String from = clip.sourceDeviceName() != null ? clip.sourceDeviceName() : "Paired Device";
        String preview = summarize(clip);
        String suffix = opened ? " (Opened in browser)" : (copied ? " (Copied to clipboard)" : "");
        trayController.notifyInfo("Clip from " + from, preview + suffix);
    }

    void setCurrentCredentialsForTest(AgentCredentials credentials) {
        this.currentCredentials = credentials;
    }

    @Override
    public void onTogglePause(boolean paused) {
        clipboardWatcher.setPaused(paused);
        refreshTrayState();
    }

    @Override
    public void onPauseForMinutes(int minutes) {
        clipboardWatcher.pauseFor(Duration.ofMinutes(minutes));
        refreshTrayState();
        trayController.notifyInfo(
                "Privacy Pause Enabled",
                "Clipboard auto-capture paused for " + minutes + " minutes."
        );
    }

    @Override
    public void onToggleAutoCopy(boolean autoCopy) {
        AgentCredentials creds = currentCredentials;
        if (creds == null || !creds.isPaired()) {
            return;
        }
        updatePreferencesAsync(creds, autoCopy, creds.autoOpenUrls());
    }

    @Override
    public void onToggleAutoOpen(boolean autoOpen) {
        AgentCredentials creds = currentCredentials;
        if (creds == null || !creds.isPaired()) {
            return;
        }
        updatePreferencesAsync(creds, creds.autoCopyEnabled(), autoOpen);
    }

    @Override
    public void onOpenWebVault() {
        browserOpener.openUrl(config.webUrl());
    }

    @Override
    public void onPairWithCode(String serverUrl, String code, Consumer<PairingResult> resultCallback) {
        Thread.startVirtualThread(() -> {
            String targetServer = (serverUrl != null && !serverUrl.isBlank())
                    ? AgentConfig.trimTrailingSlash(serverUrl)
                    : currentServerUrl;
            PairingResult result = pairingService.pair(targetServer, config.webUrl(), code, config.deviceName());
            if (result instanceof PairingResult.Success success) {
                currentServerUrl = success.credentials().serverUrl();
                currentCredentials = success.credentials();
                activatePairedSync();
                trayController.notifyInfo(
                        "ClipBridge is running",
                        "Connected as " + currentCredentials.deviceName()
                );
            }
            if (resultCallback != null) {
                resultCallback.accept(result);
            }
        });
    }

    @Override
    public void onUnpair() {
        clipboardWatcher.stop();
        stompClient.stop();
        wsConnected.set(false);
        try {
            credentialsStore.clearTokenPreservingDevice(currentServerUrl, config.webUrl(), config.deviceName());
            currentCredentials = credentialsStore.load().orElse(null);
        } catch (IOException ex) {
            log.warn("Failed clearing credentials file: {}", ex.getMessage());
            currentCredentials = currentCredentials != null
                    ? currentCredentials.withoutToken(currentServerUrl, config.webUrl())
                    : null;
        }
        refreshTrayState();
        trayController.notifyInfo("Unpaired", "Desktop agent disconnected from ClipBridge.");
        if (!config.headless() && !GraphicsEnvironment.isHeadless()) {
            trayController.showPairingWindow(currentServerUrl);
        }
    }

    @Override
    public void onExit() {
        shutdown();
        System.exit(0);
    }

    private void pairSynchronously(String code) {
        PairingResult result = pairingService.pair(currentServerUrl, config.webUrl(), code, config.deviceName());
        switch (result) {
            case PairingResult.Success success -> {
                currentServerUrl = success.credentials().serverUrl();
                currentCredentials = success.credentials();
                refreshTrayState();
            }
            case PairingResult.Failure failure -> throw new IllegalStateException(failure.message());
        }
    }

    private void activatePairedSync() {
        refreshPreferencesFromServer();
        clipboardWatcher.start();
        stompClient.start();
        refreshTrayState();
    }

    private void refreshPreferencesFromServer() {
        AgentCredentials creds = currentCredentials;
        if (creds == null || !creds.isPaired()) {
            return;
        }
        try {
            List<DeviceResponse> devices = apiClient.listDevices(creds);
            devices.stream()
                    .filter(d -> creds.deviceUuid().equals(d.deviceUuid()))
                    .findFirst()
                    .ifPresent(self -> {
                        AgentCredentials updated = creds.withPreferences(self.autoCopyEnabled(), self.autoOpenUrls());
                        currentCredentials = updated;
                        try {
                            credentialsStore.save(updated);
                        } catch (IOException ignored) {
                            // Keep in-memory state
                        }
                    });
        } catch (ApiClientException ex) {
            if (ex.isUnauthorized()) {
                handleAuthRevoked();
            } else {
                log.debug("Could not refresh preferences: {}", ex.getMessage());
            }
        } catch (Exception ex) {
            log.debug("Could not refresh preferences: {}", ex.getMessage());
        }
    }

    private void updatePreferencesAsync(AgentCredentials creds, boolean autoCopy, boolean autoOpen) {
        Thread.startVirtualThread(() -> {
            try {
                DeviceResponse updatedDevice = apiClient.updatePreferences(creds, autoCopy, autoOpen);
                AgentCredentials next = creds.withPreferences(
                        updatedDevice.autoCopyEnabled(),
                        updatedDevice.autoOpenUrls()
                );
                currentCredentials = next;
                credentialsStore.save(next);
                refreshTrayState();
            } catch (ApiClientException ex) {
                if (ex.isUnauthorized()) {
                    handleAuthRevoked();
                } else {
                    trayController.notifyWarning("Failed to update preferences: " + ex.getMessage());
                    refreshTrayState();
                }
            } catch (Exception ex) {
                trayController.notifyWarning("Failed to update preferences: " + ex.getMessage());
                refreshTrayState();
            }
        });
    }

    private void handleWsStateChange(boolean connected) {
        wsConnected.set(connected);
        refreshTrayState();
    }

    private void handleAuthRevoked() {
        log.error("Device credentials revoked or invalid; stopping sync until re-paired");
        clipboardWatcher.stop();
        stompClient.stop();
        wsConnected.set(false);
        try {
            credentialsStore.clearTokenPreservingDevice(config.serverUrl(), config.deviceName());
            currentCredentials = credentialsStore.load().orElse(null);
        } catch (IOException ignored) {
            currentCredentials = currentCredentials != null ? currentCredentials.withoutToken(config.serverUrl()) : null;
        }
        refreshTrayState();
        trayController.notifyWarning("Device token was revoked. Please pair this computer again.");
    }

    private void promptCliPairingIfAvailable() {
        if (System.console() == null) {
            return;
        }
        System.out.print("ClipBridge Agent is not paired. Enter 6-digit pairing code (or press Enter to skip): ");
        try {
            BufferedReader reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
            String line = reader.readLine();
            if (line != null && line.trim().matches("^\\d{6}$")) {
                pairSynchronously(line.trim());
            }
        } catch (Exception ex) {
            log.warn("CLI pairing aborted: {}", ex.getMessage());
        }
    }

    private void refreshTrayState() {
        AgentCredentials creds = currentCredentials;
        boolean paired = creds != null && creds.isPaired();
        boolean autoCopy = creds == null || creds.autoCopyEnabled();
        boolean autoOpen = creds != null && creds.autoOpenUrls();
        trayController.updateState(
                paired,
                wsConnected.get(),
                clipboardWatcher.isPaused(),
                clipboardWatcher.isTimedPauseActive(),
                autoCopy,
                autoOpen
        );
    }

    private String summarize(ClipPushMessage clip) {
        if ("IMAGE".equalsIgnoreCase(clip.contentType())) {
            return "Screenshot image ready in ClipBridge";
        }
        String raw = clip.rawContent() == null ? "" : clip.rawContent().trim();
        return raw.length() <= 80 ? raw : raw.substring(0, 77) + "...";
    }
}
