package com.clipbridge.sync.clip;

import com.clipbridge.sync.clip.dto.ClipCreatedEvent;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Internal HTTP client forwarding ClipCreatedEvent payloads to clip-vault-service.
 */
@Component
public class VaultEventClient {

    public static final String INTERNAL_EVENTS_PATH = "/internal/clips/events";

    private final RestClient restClient;

    public VaultEventClient(
            RestClient.Builder restClientBuilder,
            @Value("${clipbridge.internal.vault-base-url:http://localhost:8082}") String vaultBaseUrl,
            @Value("${clipbridge.internal.secret}") String internalSecret
    ) {
        this.restClient = restClientBuilder
                .baseUrl(vaultBaseUrl)
                .defaultHeader("X-Internal-Secret", internalSecret)
                .build();
    }

    public void postEvent(ClipCreatedEvent event) {
        restClient.post()
                .uri(INTERNAL_EVENTS_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .body(event)
                .retrieve()
                .toBodilessEntity();
    }
}
