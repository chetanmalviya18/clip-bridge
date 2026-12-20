package com.clipbridge.agent.clipboard;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.clipbridge.agent.client.ApiClientException;
import com.clipbridge.agent.client.SyncApiClient;
import com.clipbridge.agent.client.dto.ClipPushResponse;
import com.clipbridge.agent.client.dto.DeviceTokenResponse;
import com.clipbridge.agent.config.AgentConfig;
import com.clipbridge.agent.config.AgentCredentials;
import com.clipbridge.agent.config.CredentialsStore;
import com.clipbridge.agent.pairing.PairingService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogPrivacyTest {

    @TempDir
    Path tempDir;

    @Test
    void logsNeverExposeClipboardContentTokensOrPairingCodes() throws Exception {
        String sensitiveOtpText = "otp 482910";
        String rejectedNormalClip = "UNIQUE_CLIP_TEXT_DO_NOT_LOG_987654";
        String issuedToken = "secret.jwt.token.DO_NOT_LOG_XYZ";
        String pairingCode = "849201";

        Logger agentLogger = (Logger) LoggerFactory.getLogger("com.clipbridge.agent");
        ListAppender<ILoggingEvent> listAppender = new ListAppender<>();
        listAppender.start();
        agentLogger.addAppender(listAppender);

        try {
            AgentConfig config = new AgentConfig(
                    "http://localhost:8081", "http://localhost:5173", 350L, 1024, 2048,
                    tempDir.resolve("credentials.json"), null, true, "PrivacyTestPC"
            );
            AgentCredentials creds = new AgentCredentials(
                    "dev-privacy-1", issuedToken, "PrivacyTestPC", 1L, "http://localhost:8081", true, false
            );

            // 1. Capture logs from sensitive filter block + API failure + 401 revocation
            String[] clipboardTextHolder = {sensitiveOtpText};
            ClipboardGateway gateway = new ClipboardGateway() {
                @Override
                public Optional<ClipboardSnapshot> readCurrent() {
                    String value = clipboardTextHolder[0];
                    return Optional.of(new ClipboardSnapshot.TextSnapshot(
                            value, value.getBytes(StandardCharsets.UTF_8)
                    ));
                }

                @Override
                public boolean writeText(String text) {
                    return true;
                }
            };

            SyncApiClient apiClient = new SyncApiClient() {
                @Override
                public ClipPushResponse pushTextClip(AgentCredentials c, String content, String contentType) {
                    throw new ApiClientException(400, "Payload rejected by test");
                }

                @Override
                public DeviceTokenResponse pairDevice(String s, String code, String d, String u) {
                    return new DeviceTokenResponse(issuedToken, u, 1L, d, "DESKTOP_AGENT");
                }
            };

            ClipboardWatcher watcher = new ClipboardWatcher(config, () -> creds, gateway, apiClient, null, null);
            watcher.pollOnce();

            clipboardTextHolder[0] = rejectedNormalClip;
            watcher.pollOnce();

            // 2. Capture logs from pairing
            PairingService pairingService = new PairingService(apiClient, new CredentialsStore(config.credentialsPath()));
            pairingService.pair("http://localhost:8081", "http://localhost:5173", pairingCode, "PrivacyTestPC");

            // 3. Assert logs were actually emitted and zero sensitive values appear in any log message
            assertFalse(listAppender.list.isEmpty(), "Expected agent log events during test run");
            for (ILoggingEvent event : listAppender.list) {
                String msg = event.getFormattedMessage();
                assertFalse(msg.contains("482910"), "Log exposed OTP clip text: " + msg);
                assertFalse(msg.contains(rejectedNormalClip), "Log exposed clipboard text: " + msg);
                assertFalse(msg.contains(issuedToken), "Log exposed device token: " + msg);
                assertFalse(msg.contains(pairingCode), "Log exposed pairing code: " + msg);
            }
        } finally {
            agentLogger.detachAppender(listAppender);
            listAppender.stop();
        }
    }

    @Test
    void packagedLogbackConfigWritesRotatingLogInUserHomeClipbridge() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/logback.xml")) {
            assertNotNull(in, "logback.xml must be packaged in main resources");
            String xml = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(xml.contains(".clipbridge/agent.log"));
            assertTrue(xml.contains("RollingFileAppender"));
            assertTrue(xml.contains("SizeBasedTriggeringPolicy"));
            assertTrue(xml.contains("<maxFileSize>"));
        }
    }
}
