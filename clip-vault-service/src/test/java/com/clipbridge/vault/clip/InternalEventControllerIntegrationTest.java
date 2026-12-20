package com.clipbridge.vault.clip;

import com.clipbridge.vault.clip.dto.ClipCreatedEvent;
import com.clipbridge.vault.enrichment.UrlEnrichmentService;
import com.clipbridge.vault.security.InternalSecretFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class InternalEventControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ClipItemRepository clipItemRepository;

    @Value("${clipbridge.jwt.secret}")
    private String jwtSecret;

    @Value("${clipbridge.internal.secret}")
    private String internalSecret;

    @MockitoBean
    private UrlEnrichmentService urlEnrichmentService;

    @MockitoBean
    private StringRedisTemplate redisTemplate;

    @Test
    void rejectsMissingWrongSecretAndUserJwt() throws Exception {
        ClipCreatedEvent event = new ClipCreatedEvent(
                UUID.randomUUID(), 10L, "dev-1", null,
                ClipContentType.TEXT, "hello", "hash-1", Map.of(), Instant.now()
        );
        String body = objectMapper.writeValueAsString(event);
        String userJwt = mintUserToken(10L, "owner@example.com");

        mockMvc.perform(post("/internal/clips/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/internal/clips/events")
                        .header(InternalSecretFilter.HEADER_INTERNAL_SECRET, "wrong-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/internal/clips/events")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void persistsNonUrlEventWithoutTriggeringEnrichment() throws Exception {
        UUID clipUuid = UUID.randomUUID();
        ClipCreatedEvent event = new ClipCreatedEvent(
                clipUuid, 15L, "dev-1", null,
                ClipContentType.TEXT, "git status", "hash-cmd", Map.of(), Instant.now()
        );

        mockMvc.perform(post("/internal/clips/events")
                        .header(InternalSecretFilter.HEADER_INTERNAL_SECRET, internalSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(event)))
                .andExpect(status().isAccepted());

        ClipItem saved = clipItemRepository.findByClipUuid(clipUuid).orElseThrow();
        assertEquals(ClipContentType.COMMAND, saved.getContentType());
        assertEquals("git status", saved.getRawContent());
        verify(urlEnrichmentService, never()).enrichAsync(any());
    }

    @Test
    void skipsDuplicateClipUuidIdempotently() throws Exception {
        UUID clipUuid = UUID.randomUUID();
        ClipCreatedEvent event = new ClipCreatedEvent(
                clipUuid, 22L, "dev-1", null,
                ClipContentType.TEXT, "duplicate test", "hash-dup", Map.of(), Instant.now()
        );
        String body = objectMapper.writeValueAsString(event);

        mockMvc.perform(post("/internal/clips/events")
                        .header(InternalSecretFilter.HEADER_INTERNAL_SECRET, internalSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted());

        mockMvc.perform(post("/internal/clips/events")
                        .header(InternalSecretFilter.HEADER_INTERNAL_SECRET, internalSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted());

        assertEquals(1, clipItemRepository.findByUserId(22L).size());
    }

    @Test
    void persistsUrlEventAndTriggersAsyncEnrichment() throws Exception {
        UUID clipUuid = UUID.randomUUID();
        ClipCreatedEvent event = new ClipCreatedEvent(
                clipUuid, 33L, "dev-1", null,
                ClipContentType.URL, "https://spring.io/guides", "hash-url", Map.of(), Instant.now()
        );

        mockMvc.perform(post("/internal/clips/events")
                        .header(InternalSecretFilter.HEADER_INTERNAL_SECRET, internalSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(event)))
                .andExpect(status().isAccepted());

        assertTrue(clipItemRepository.existsByClipUuid(clipUuid));
        verify(urlEnrichmentService).enrichAsync(clipUuid);
    }

    private String mintUserToken(Long userId, String email) {
        SecretKey key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(email)
                .claim("userId", userId)
                .claim("deviceUuid", "dev-1")
                .claim("deviceType", "WEB_PWA")
                .claim("tokenType", "USER")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(3600)))
                .signWith(key)
                .compact();
    }
}
