package com.clipbridge.sync.clip;

import com.clipbridge.sync.clip.dto.ClipContentType;
import com.clipbridge.sync.clip.dto.ClipCreatedEvent;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withAccepted;

class VaultEventClientTest {

    @Test
    void postsClipCreatedEventWithInternalSecretHeader() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        VaultEventClient client = new VaultEventClient(builder, "http://localhost:8082", "test-internal-secret");
        UUID clipUuid = UUID.randomUUID();
        ClipCreatedEvent event = new ClipCreatedEvent(
                clipUuid,
                42L,
                "dev-1",
                null,
                ClipContentType.URL,
                "https://spring.io",
                "hash123",
                Map.of(),
                Instant.parse("2026-12-20T10:00:00Z")
        );

        server.expect(requestTo("http://localhost:8082/internal/clips/events"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Internal-Secret", "test-internal-secret"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().string(containsString(clipUuid.toString())))
                .andExpect(content().string(containsString("https://spring.io")))
                .andRespond(withAccepted());

        client.postEvent(event);
        server.verify();
    }
}
