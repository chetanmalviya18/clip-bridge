package com.clipbridge.vault.clip;

import com.clipbridge.vault.watchdog.ForgottenLinkWatchdog;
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
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ClipVaultControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ClipItemRepository clipItemRepository;

    @Autowired
    private ClipAttachmentRepository attachmentRepository;

    @Autowired
    private ForgottenLinkWatchdog watchdog;

    @Value("${clipbridge.jwt.secret}")
    private String jwtSecret;

    @MockitoBean
    private StringRedisTemplate redisTemplate;

    @Test
    void listsFiltersSearchesAndOrdersPinnedFirstScopedToUser() throws Exception {
        Instant now = Instant.now();
        ClipItem olderPinned = saveClip(1L, ClipContentType.COMMAND, "docker ps -a", ClipStatus.UNOPENED,
                true, false, Map.of("lineCount", 1), now.minus(2, ChronoUnit.HOURS));
        ClipItem newerJavaJob = saveClip(1L, ClipContentType.URL, "https://linkedin.com/jobs/view/123",
                ClipStatus.UNOPENED, false, true,
                Map.of("title", "Java Spring Boot Engineer", "domain", "linkedin.com"),
                now.minus(1, ChronoUnit.HOURS));
        saveClip(2L, ClipContentType.URL, "https://example.com/other-user",
                ClipStatus.UNOPENED, true, true, Map.of("title", "Java Secret"), now);

        String user1Jwt = mintUserToken(1L, "user1@example.com");

        // All for user 1 -> pinned command comes before newer unpinned URL; user 2 item excluded
        mockMvc.perform(get("/api/v1/clips")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + user1Jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].clipUuid").value(olderPinned.getClipUuid().toString()))
                .andExpect(jsonPath("$.content[0].isPinned").value(true))
                .andExpect(jsonPath("$.content[1].clipUuid").value(newerJavaJob.getClipUuid().toString()))
                .andExpect(jsonPath("$.content[1].isOverdue").value(true));

        // Partial keyword search matches title ("jav" -> "Java Spring Boot Engineer")
        mockMvc.perform(get("/api/v1/clips")
                        .param("q", "jav")
                        .param("isOverdue", "true")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + user1Jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].clipUuid").value(newerJavaJob.getClipUuid().toString()));
    }

    @Test
    void updatesStatusAndPinAndEnforcesCrossUserIsolation() throws Exception {
        ClipItem ownerClip = saveClip(10L, ClipContentType.URL, "https://spring.io",
                ClipStatus.UNOPENED, false, true, Map.of("domain", "spring.io"), Instant.now().minus(26, ChronoUnit.HOURS));

        String ownerJwt = mintUserToken(10L, "owner@example.com");
        String intruderJwt = mintUserToken(99L, "intruder@example.com");

        // Intruder gets 403 on status, pin, delete
        mockMvc.perform(patch("/api/v1/clips/{id}/status", ownerClip.getClipUuid())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + intruderJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"OPENED\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/v1/clips/{id}/pin", ownerClip.getClipUuid())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + intruderJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pinned\":true}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/v1/clips/{id}", ownerClip.getClipUuid())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + intruderJwt))
                .andExpect(status().isForbidden());

        // Owner marks OPENED -> clears overdue, sets openedAt, publishes STATUS_UPDATED
        mockMvc.perform(patch("/api/v1/clips/{id}/status", ownerClip.getClipUuid())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"OPENED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OPENED"))
                .andExpect(jsonPath("$.isOverdue").value(false))
                .andExpect(jsonPath("$.openedAt").isNotEmpty());

        verify(redisTemplate).convertAndSend(eq("user:clips:10"), contains("\"eventType\":\"STATUS_UPDATED\""));

        // Owner toggles pin -> publishes PIN_UPDATED
        mockMvc.perform(patch("/api/v1/clips/{id}/pin", ownerClip.getClipUuid())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pinned\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isPinned").value(true));

        verify(redisTemplate).convertAndSend(eq("user:clips:10"), contains("\"eventType\":\"PIN_UPDATED\""));
    }

    @Test
    void deletesClipWithAttachmentAndPublishesDeletedEvent() throws Exception {
        ClipItem imageClip = saveClip(15L, ClipContentType.IMAGE, "/api/v1/clips/img/image",
                ClipStatus.UNOPENED, false, false, Map.of("mimeType", "image/png"), Instant.now());
        attachmentRepository.save(ClipAttachment.builder()
                .clipUuid(imageClip.getClipUuid())
                .userId(15L)
                .mimeType("image/png")
                .sizeBytes(4)
                .data(new byte[]{1, 2, 3, 4})
                .build());

        String ownerJwt = mintUserToken(15L, "img@example.com");

        mockMvc.perform(delete("/api/v1/clips/{id}", imageClip.getClipUuid())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerJwt))
                .andExpect(status().isNoContent());

        assertFalse(clipItemRepository.existsByClipUuid(imageClip.getClipUuid()));
        assertFalse(attachmentRepository.existsById(imageClip.getClipUuid()));
        verify(redisTemplate).convertAndSend(eq("user:clips:15"), contains("\"eventType\":\"DELETED\""));
    }

    @Test
    void watchdogMarksOnlyStaleUnopenedUrlsOnce() {
        Instant oldTime = Instant.now().minus(25, ChronoUnit.HOURS);
        Instant recentTime = Instant.now().minus(2, ChronoUnit.HOURS);

        ClipItem staleUrl = saveClip(21L, ClipContentType.URL, "https://stale.example/job",
                ClipStatus.UNOPENED, false, false, Map.of(), oldTime);
        ClipItem openedUrl = saveClip(21L, ClipContentType.URL, "https://opened.example/job",
                ClipStatus.OPENED, false, false, Map.of(), oldTime);
        ClipItem staleCommand = saveClip(21L, ClipContentType.COMMAND, "mvn test",
                ClipStatus.UNOPENED, false, false, Map.of(), oldTime);
        ClipItem recentUrl = saveClip(21L, ClipContentType.URL, "https://recent.example/job",
                ClipStatus.UNOPENED, false, false, Map.of(), recentTime);

        int firstPass = watchdog.flagOverdueLinks();
        int secondPass = watchdog.flagOverdueLinks();

        assertEquals(1, firstPass);
        assertEquals(0, secondPass);
        assertTrue(clipItemRepository.findByClipUuid(staleUrl.getClipUuid()).orElseThrow().isOverdue());
        assertFalse(clipItemRepository.findByClipUuid(openedUrl.getClipUuid()).orElseThrow().isOverdue());
        assertFalse(clipItemRepository.findByClipUuid(staleCommand.getClipUuid()).orElseThrow().isOverdue());
        assertFalse(clipItemRepository.findByClipUuid(recentUrl.getClipUuid()).orElseThrow().isOverdue());
    }

    private ClipItem saveClip(
            Long userId,
            ClipContentType type,
            String rawContent,
            ClipStatus status,
            boolean pinned,
            boolean overdue,
            Map<String, Object> metadata,
            Instant createdAt
    ) {
        return clipItemRepository.save(ClipItem.builder()
                .clipUuid(UUID.randomUUID())
                .userId(userId)
                .sourceDeviceUuid("dev-1")
                .contentType(type)
                .rawContent(rawContent)
                .contentHash("hash-" + UUID.randomUUID())
                .status(status)
                .pinned(pinned)
                .overdue(overdue)
                .metadata(metadata)
                .createdAt(createdAt)
                .build());
    }

    private String mintUserToken(Long userId, String email) {
        SecretKey key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(email)
                .claim("userId", userId)
                .claim("tokenType", "USER")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(3600)))
                .signWith(key)
                .compact();
    }
}
