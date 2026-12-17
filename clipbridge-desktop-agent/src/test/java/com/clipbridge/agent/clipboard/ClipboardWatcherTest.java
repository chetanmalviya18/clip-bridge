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
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

    @Test
    void blocksSensitiveCredentialsLocallyAndSupportsTimedPauseAutoResume() {
        AgentConfig config = new AgentConfig(
                "http://localhost:8081", 350L, 4096, 4096, Paths.get("unused.json")
        );
        AgentCredentials creds = new AgentCredentials(
                "dev-1", "tok-1", "Win", 1L, "http://localhost:8081", true, false
        );
        FakeClipboardGateway localGateway = new FakeClipboardGateway();
        RecordingSyncApiClient localApi = new RecordingSyncApiClient();
        List<String> localWarnings = new ArrayList<>();
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-17T10:00:00Z"));
        AtomicInteger autoResumeEvents = new AtomicInteger(0);
        Clock mutableClock = new Clock() {
            @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
            @Override public Clock withZone(ZoneId zone) { return this; }
            @Override public Instant instant() { return now.get(); }
        };

        ClipboardWatcher timedWatcher = new ClipboardWatcher(
                config,
                () -> creds,
                localGateway,
                localApi,
                localWarnings::add,
                null,
                mutableClock,
                autoResumeEvents::incrementAndGet
        );

        // OTP & bank password blocked with zero uploads
        localGateway.setText("482910");
        timedWatcher.pollOnce();
        localGateway.setText("Bank@2026#");
        timedWatcher.pollOnce();
        assertTrue(localApi.pushedContents.isEmpty());
        assertEquals(2, localWarnings.size());

        // 5-minute pause blocks normal URLs until clock advances 5 minutes
        timedWatcher.pauseFor(Duration.ofMinutes(5));
        assertTrue(timedWatcher.isTimedPauseActive());
        localGateway.setText("https://spring.io");
        timedWatcher.pollOnce();
        assertTrue(localApi.pushedContents.isEmpty());

        now.set(now.get().plus(Duration.ofMinutes(5)).plusSeconds(1));
        timedWatcher.pollOnce();
        assertFalse(timedWatcher.isTimedPauseActive());
        assertEquals(1, autoResumeEvents.get());
        assertEquals(List.of("https://spring.io"), localApi.pushedContents);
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
