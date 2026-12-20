package com.clipbridge.agent;

import com.clipbridge.agent.client.SyncApiClient;
import com.clipbridge.agent.client.dto.ClipPushMessage;
import com.clipbridge.agent.clipboard.ClipboardGateway;
import com.clipbridge.agent.clipboard.ClipboardSnapshot;
import com.clipbridge.agent.clipboard.ClipboardWatcher;
import com.clipbridge.agent.config.AgentConfig;
import com.clipbridge.agent.config.AgentCredentials;
import com.clipbridge.agent.config.CredentialsStore;
import com.clipbridge.agent.desktop.BrowserOpener;
import com.clipbridge.agent.desktop.TrayController;
import com.clipbridge.agent.pairing.PairingResult;
import com.clipbridge.agent.ws.StompWebSocketClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class AgentControllerTest {

    @TempDir
    Path tempDir;

    @Test
    void incomingClipsRespectPreferencesAutoCopyAutoOpenAndSelfFilter() {
        AgentConfig config = new AgentConfig(
                "http://localhost:8081", "http://localhost:5173", 350L, 1024, 2048,
                tempDir.resolve("creds.json"), null, true, "Test Desktop"
        );
        CredentialsStore store = new CredentialsStore(config.credentialsPath());
        SyncApiClient apiClient = new SyncApiClient();
        List<String> copiedTexts = new ArrayList<>();
        ClipboardGateway gateway = new ClipboardGateway() {
            @Override
            public Optional<ClipboardSnapshot> readCurrent() {
                return Optional.empty();
            }

            @Override
            public boolean writeText(String text) {
                copiedTexts.add(text);
                return true;
            }
        };

        List<String> openedUrls = new ArrayList<>();
        BrowserOpener browserOpener = new BrowserOpener() {
            @Override
            public boolean openUrl(String rawUrl) {
                openedUrls.add(rawUrl);
                return true;
            }
        };

        AgentCredentials creds = new AgentCredentials(
                "desktop-1", "tok-1", "Desktop", 1L, "http://localhost:8081", true, true
        );
        ClipboardWatcher watcher = new ClipboardWatcher(config, () -> creds, gateway, apiClient, null, null);
        TrayController tray = new TrayController(config, new NoOpActions());
        StompWebSocketClient stomp = new StompWebSocketClient(() -> creds, null, null, null);

        AgentController controller = new AgentController(
                config, store, apiClient, browserOpener, tray, watcher, stomp
        );
        controller.setCurrentCredentialsForTest(creds);

        // Self-originated clip must be ignored
        controller.handleIncomingClip(new ClipPushMessage(
                UUID.randomUUID(), 1L, "desktop-1", "Desktop", null,
                "URL", "https://ignored-self.example", "h1", "UNOPENED", Map.of(), Instant.now()
        ));
        assertEquals(0, copiedTexts.size());
        assertEquals(0, openedUrls.size());

        // Remote URL -> auto-copied AND auto-opened
        controller.handleIncomingClip(new ClipPushMessage(
                UUID.randomUUID(), 1L, "mobile-1", "Pixel PWA", null,
                "URL", "https://spring.io/guides", "h2", "UNOPENED", Map.of(), Instant.now()
        ));
        assertEquals(List.of("https://spring.io/guides"), copiedTexts);
        assertEquals(List.of("https://spring.io/guides"), openedUrls);

        // Remote IMAGE -> neither copied as text nor opened
        controller.handleIncomingClip(new ClipPushMessage(
                UUID.randomUUID(), 1L, "mobile-1", "Pixel PWA", null,
                "IMAGE", "/api/v1/clips/123/image", "h3", "UNOPENED", Map.of(), Instant.now()
        ));
        assertEquals(1, copiedTexts.size());
        assertEquals(1, openedUrls.size());

        // Headless initialize returns false without throwing
        assertFalse(tray.initialize());
        BufferedImage icon = TrayController.createTrayBadgeIcon();
        assertNotNull(icon);
        assertEquals(32, icon.getWidth());
        assertEquals(32, icon.getHeight());
    }

    private static final class NoOpActions implements TrayController.Actions {
        @Override public void onTogglePause(boolean paused) {}
        @Override public void onPauseForMinutes(int minutes) {}
        @Override public void onToggleAutoCopy(boolean autoCopy) {}
        @Override public void onToggleAutoOpen(boolean autoOpen) {}
        @Override public void onOpenWebVault() {}
        @Override public void onPairWithCode(String serverUrl, String code, java.util.function.Consumer<PairingResult> cb) {}
        @Override public void onUnpair() {}
        @Override public void onExit() {}
    }
}
