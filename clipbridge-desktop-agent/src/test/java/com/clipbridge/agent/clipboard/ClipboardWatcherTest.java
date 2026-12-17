package com.clipbridge.agent.clipboard;

import com.clipbridge.agent.client.ApiClientException;
import com.clipbridge.agent.client.SyncApiClient;
import com.clipbridge.agent.client.dto.ClipPushResponse;
import com.clipbridge.agent.client.dto.ClipUploadResponse;
import com.clipbridge.agent.config.AgentConfig;
import com.clipbridge.agent.config.AgentCredentials;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClipboardWatcherTest {

    private FakeClipboardGateway gateway;
    private RecordingSyncApiClient apiClient;
    private List<String> warnings;
    private AtomicBoolean authRevoked;
    private ClipboardWatcher watcher;

    @BeforeEach
    void setUp() {
        AgentConfig config = new AgentConfig(
                "http://localhost:8081", 350L, 64, 128, Paths.get("unused.json")
        );
        AgentCredentials creds = new AgentCredentials(
                "dev-1", "tok-1", "Win", 1L, "http://localhost:8081", true, false
        );
        gateway = new FakeClipboardGateway();
        apiClient = new RecordingSyncApiClient();
        warnings = new ArrayList<>();
        authRevoked = new AtomicBoolean(false);
        watcher = new ClipboardWatcher(
                config, () -> creds, gateway, apiClient, warnings::add, () -> authRevoked.set(true)
        );
    }

    @Test
    void pushesChangedTextOnceAndPreventsRemoteEchoLoop() {
        gateway.setText("https://spring.io");
        watcher.pollOnce();
        watcher.pollOnce();

        assertEquals(1, apiClient.pushedContents.size());
        assertEquals("https://spring.io", apiClient.pushedContents.get(0));
        assertEquals("URL", apiClient.pushedTypes.get(0));

        // Incoming remote clip is written locally -> next poll must NOT re-upload it
        assertTrue(watcher.markRemoteCopied("remote snippet"));
        assertEquals("remote snippet", gateway.writtenText);
        watcher.pollOnce();
        assertEquals(1, apiClient.pushedContents.size());

        // Subsequent distinct local copy DOES upload
        gateway.setText("mvn test");
        watcher.pollOnce();
        assertEquals(2, apiClient.pushedContents.size());
        assertEquals("TEXT", apiClient.pushedTypes.get(1));
    }

    @Test
    void enforcesTextAndImageSizeLimitsAndPauseToggle() {
        gateway.setText("x".repeat(65));
        watcher.pollOnce();
        assertTrue(apiClient.pushedContents.isEmpty());
        assertEquals(1, warnings.size());

        gateway.setImage(new byte[129]);
        watcher.pollOnce();
        assertEquals(0, apiClient.uploadedCount);
        assertEquals(2, warnings.size());

        gateway.setImage(new byte[]{1, 2, 3, 4});
        watcher.pollOnce();
        assertEquals(1, apiClient.uploadedCount);

        watcher.setPaused(true);
        gateway.setText("paused copy");
        watcher.pollOnce();
        assertTrue(apiClient.pushedContents.isEmpty());
    }

    @Test
    void invokesAuthRevokedCallbackOn401() {
        apiClient.throwUnauthorized = true;
        gateway.setText("hello");
        watcher.pollOnce();
        assertTrue(authRevoked.get());
    }

    private static final class FakeClipboardGateway implements ClipboardGateway {
        private ClipboardSnapshot snapshot;
        private String writtenText;

        void setText(String text) {
            this.snapshot = new ClipboardSnapshot.TextSnapshot(text, text.getBytes(StandardCharsets.UTF_8));
        }

        void setImage(byte[] bytes) {
            this.snapshot = new ClipboardSnapshot.ImageSnapshot(bytes);
        }

        @Override
        public Optional<ClipboardSnapshot> readCurrent() {
            return Optional.ofNullable(snapshot);
        }

        @Override
        public boolean writeText(String text) {
            this.writtenText = text;
            setText(text);
            return true;
        }
    }

    private static final class RecordingSyncApiClient extends SyncApiClient {
        final List<String> pushedContents = new ArrayList<>();
        final List<String> pushedTypes = new ArrayList<>();
        int uploadedCount = 0;
        boolean throwUnauthorized = false;

        @Override
        public ClipPushResponse pushTextClip(AgentCredentials credentials, String content, String contentType) {
            if (throwUnauthorized) {
                throw new ApiClientException(401, "Device revoked");
            }
            pushedContents.add(content);
            pushedTypes.add(contentType);
            return new ClipPushResponse(UUID.randomUUID(), false);
        }

        @Override
        public ClipUploadResponse uploadPngClip(AgentCredentials credentials, byte[] pngBytes) {
            uploadedCount++;
            return new ClipUploadResponse(UUID.randomUUID(), false, "/api/v1/clips/id/image");
        }
    }
}
