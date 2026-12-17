package com.clipbridge.agent.client;

import com.clipbridge.agent.client.dto.ClipPushResponse;
import com.clipbridge.agent.client.dto.ClipUploadResponse;
import com.clipbridge.agent.client.dto.DeviceResponse;
import com.clipbridge.agent.client.dto.DeviceTokenResponse;
import com.clipbridge.agent.config.AgentCredentials;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SyncApiClientTest {

    private HttpServer server;
    private String baseUrl;
    private SyncApiClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        client = new SyncApiClient();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void pairsDevicePushesTextAndUploadsMultipartPng() throws Exception {
        UUID clipUuid = UUID.randomUUID();
        server.createContext("/api/v1/devices/pair", exchange -> {
            assertEquals("POST", exchange.getRequestMethod());
            String req = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(req.contains("\"pairingCode\":\"654321\""));
            assertTrue(req.contains("\"deviceType\":\"DESKTOP_AGENT\""));
            respond(exchange, 200, """
                    {"deviceToken":"tok-1","deviceUuid":"dev-1","userId":42,"deviceName":"Win","deviceType":"DESKTOP_AGENT"}
                    """);
        });

        server.createContext("/api/v1/clips/push", exchange -> {
            assertEquals("Bearer tok-1", exchange.getRequestHeaders().getFirst("Authorization"));
            respond(exchange, 202, "{\"clipUuid\":\"" + clipUuid + "\",\"deduplicated\":false}");
        });

        server.createContext("/api/v1/clips/upload", exchange -> {
            assertTrue(exchange.getRequestHeaders().getFirst("Content-Type").startsWith("multipart/form-data; boundary="));
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1);
            assertTrue(body.contains("filename=\"screenshot.png\""));
            assertTrue(body.contains("PNGDATA"));
            respond(exchange, 202, "{\"clipUuid\":\"" + clipUuid + "\",\"deduplicated\":false,\"imageUrl\":\"/api/v1/clips/" + clipUuid + "/image\"}");
        });

        server.createContext("/api/v1/devices/dev-1/preferences", exchange -> {
            assertEquals("PATCH", exchange.getRequestMethod());
            respond(exchange, 200, """
                    {"deviceUuid":"dev-1","deviceName":"Win","deviceType":"DESKTOP_AGENT","autoCopyEnabled":false,"autoOpenUrls":true,"online":true}
                    """);
        });

        DeviceTokenResponse paired = client.pairDevice(baseUrl, "654321", "Win", "dev-1");
        assertEquals("tok-1", paired.deviceToken());

        AgentCredentials creds = new AgentCredentials("dev-1", "tok-1", "Win", 42L, baseUrl, true, false);
        ClipPushResponse pushRes = client.pushTextClip(creds, "https://spring.io", "URL");
        assertEquals(clipUuid, pushRes.clipUuid());
        assertFalse(pushRes.deduplicated());

        ClipUploadResponse uploadRes = client.uploadPngClip(creds, "PNGDATA".getBytes(StandardCharsets.ISO_8859_1));
        assertEquals(clipUuid, uploadRes.clipUuid());

        DeviceResponse updatedPrefs = client.updatePreferences(creds, false, true);
        assertFalse(updatedPrefs.autoCopyEnabled());
        assertTrue(updatedPrefs.autoOpenUrls());
    }

    @Test
    void throwsTypedUnauthorizedExceptionOn401() {
        server.createContext("/api/v1/devices", exchange ->
                respond(exchange, 401, "{\"message\":\"Device revoked\"}"));

        AgentCredentials creds = new AgentCredentials("dev-1", "bad-tok", "Win", 42L, baseUrl, true, false);
        ApiClientException ex = assertThrows(ApiClientException.class, () -> client.listDevices(creds));
        assertTrue(ex.isUnauthorized());
        assertEquals("Device revoked", ex.getMessage());
    }

    private void respond(com.sun.net.httpserver.HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
