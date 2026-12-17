package com.clipbridge.agent.client;

import com.clipbridge.agent.client.dto.ClipPushResponse;
import com.clipbridge.agent.client.dto.ClipUploadResponse;
import com.clipbridge.agent.client.dto.DevicePreferencesRequest;
import com.clipbridge.agent.client.dto.DeviceResponse;
import com.clipbridge.agent.client.dto.DeviceTokenResponse;
import com.clipbridge.agent.client.dto.PairDeviceRequest;
import com.clipbridge.agent.client.dto.PushClipRequest;
import com.clipbridge.agent.config.AgentCredentials;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * Lightweight JDK 21 HttpClient wrapper for device-sync-service (:8081) REST APIs.
 */
public class SyncApiClient {

    private static final String DEVICE_TYPE_DESKTOP_AGENT = "DESKTOP_AGENT";
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public SyncApiClient() {
        this(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(),
                new ObjectMapper().registerModule(new JavaTimeModule())
        );
    }

    public SyncApiClient(HttpClient httpClient, ObjectMapper objectMapper) {
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
    }

    public DeviceTokenResponse pairDevice(
            String serverUrl,
            String pairingCode,
            String deviceName,
            String deviceUuid
    ) throws IOException, InterruptedException {
        PairDeviceRequest payload = new PairDeviceRequest(
                pairingCode,
                deviceName,
                DEVICE_TYPE_DESKTOP_AGENT,
                deviceUuid
        );
        return sendJson(
                serverUrl + "/api/v1/devices/pair",
                "POST",
                null,
                payload,
                DeviceTokenResponse.class
        );
    }

    public List<DeviceResponse> listDevices(AgentCredentials credentials)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(credentials.serverUrl() + "/api/v1/devices"))
                .timeout(REQUEST_TIMEOUT)
                .header("Authorization", "Bearer " + credentials.deviceToken())
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        ensureSuccess(response);
        return objectMapper.readValue(response.body(), new TypeReference<>() {
        });
    }

    public DeviceResponse updatePreferences(
            AgentCredentials credentials,
            boolean autoCopyEnabled,
            boolean autoOpenUrls
    ) throws IOException, InterruptedException {
        String encodedUuid = URLEncoder.encode(credentials.deviceUuid(), StandardCharsets.UTF_8);
        String url = credentials.serverUrl() + "/api/v1/devices/" + encodedUuid + "/preferences";
        return sendJson(
                url,
                "PATCH",
                credentials.deviceToken(),
                new DevicePreferencesRequest(autoCopyEnabled, autoOpenUrls),
                DeviceResponse.class
        );
    }

    public ClipPushResponse pushTextClip(
            AgentCredentials credentials,
            String content,
            String contentType
    ) throws IOException, InterruptedException {
        PushClipRequest payload = new PushClipRequest(content, contentType, null);
        return sendJson(
                credentials.serverUrl() + "/api/v1/clips/push",
                "POST",
                credentials.deviceToken(),
                payload,
                ClipPushResponse.class
        );
    }

    public ClipUploadResponse uploadPngClip(
            AgentCredentials credentials,
            byte[] pngBytes
    ) throws IOException, InterruptedException {
        String boundary = "----ClipBridgeBoundary" + UUID.randomUUID().toString().replace("-", "");
        byte[] multipartBody = buildMultipartPngBody(boundary, pngBytes);

        HttpRequest request = HttpRequest.newBuilder(URI.create(credentials.serverUrl() + "/api/v1/clips/upload"))
                .timeout(REQUEST_TIMEOUT)
                .header("Authorization", "Bearer " + credentials.deviceToken())
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(multipartBody))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        ensureSuccess(response);
        return objectMapper.readValue(response.body(), ClipUploadResponse.class);
    }

    private <T> T sendJson(
            String url,
            String method,
            String bearerToken,
            Object bodyObject,
            Class<T> responseType
    ) throws IOException, InterruptedException {
        String json = objectMapper.writeValueAsString(bodyObject);
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));

        if (bearerToken != null && !bearerToken.isBlank()) {
            builder.header("Authorization", "Bearer " + bearerToken);
        }

        HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        ensureSuccess(response);
        return objectMapper.readValue(response.body(), responseType);
    }

    private void ensureSuccess(HttpResponse<String> response) {
        int status = response.statusCode();
        if (status >= 200 && status < 300) {
            return;
        }
        String message = extractErrorMessage(response.body(), status);
        throw new ApiClientException(status, message);
    }

    private String extractErrorMessage(String body, int status) {
        if (body != null && !body.isBlank()) {
            try {
                JsonNode node = objectMapper.readTree(body);
                if (node.hasNonNull("message")) {
                    return node.get("message").asText();
                }
            } catch (IOException ignored) {
                // Fall back to HTTP status string
            }
        }
        return "HTTP request failed with status " + status;
    }

    static byte[] buildMultipartPngBody(String boundary, byte[] pngBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        String header = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"screenshot.png\"\r\n"
                + "Content-Type: image/png\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.UTF_8));
        out.write(pngBytes);
        out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return out.toByteArray();
    }
}
