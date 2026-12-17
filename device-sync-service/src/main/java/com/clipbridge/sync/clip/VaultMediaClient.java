package com.clipbridge.sync.clip;

import com.clipbridge.sync.clip.dto.InternalMediaResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.UUID;

/**
 * Internal HTTP client forwarding <= 2 MB screenshot bytes to clip-vault-service.
 */
@Component
public class VaultMediaClient {

    private final RestClient restClient;

    public VaultMediaClient(
            RestClient.Builder restClientBuilder,
            @Value("${clipbridge.internal.vault-base-url:http://localhost:8082}") String vaultBaseUrl,
            @Value("${clipbridge.internal.secret}") String internalSecret
    ) {
        this.restClient = restClientBuilder
                .baseUrl(vaultBaseUrl)
                .defaultHeader("X-Internal-Secret", internalSecret)
                .build();
    }

    public InternalMediaResponse uploadMedia(
            UUID clipUuid,
            Long userId,
            String sourceDeviceUuid,
            String targetDeviceUuid,
            String contentHash,
            MultipartFile file
    ) {
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw new IllegalArgumentException("Unable to read uploaded screenshot", ex);
        }

        String filename = file.getOriginalFilename() != null && !file.getOriginalFilename().isBlank()
                ? file.getOriginalFilename()
                : "screenshot.png";

        ByteArrayResource resource = new ByteArrayResource(bytes) {
            @Override
            public String getFilename() {
                return filename;
            }
        };

        HttpHeaders fileHeaders = new HttpHeaders();
        fileHeaders.setContentType(MediaType.parseMediaType(
                file.getContentType() != null ? file.getContentType() : MediaType.IMAGE_PNG_VALUE
        ));

        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("clipUuid", clipUuid.toString());
        body.add("userId", userId.toString());
        body.add("sourceDeviceUuid", sourceDeviceUuid);
        if (targetDeviceUuid != null && !targetDeviceUuid.isBlank()) {
            body.add("targetDeviceUuid", targetDeviceUuid);
        }
        body.add("contentHash", contentHash);
        body.add("file", new HttpEntity<>(resource, fileHeaders));

        return restClient.post()
                .uri("/internal/clips/media")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(body)
                .retrieve()
                .body(InternalMediaResponse.class);
    }
}
