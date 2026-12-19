package com.clipbridge.vault.clip;

import com.clipbridge.vault.clip.dto.ClipResponse;
import com.clipbridge.vault.clip.dto.PageResponse;
import com.clipbridge.vault.watchdog.ForgottenLinkWatchdog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies real PostgreSQL 16 Flyway schema, generated tsvector + escaped ILIKE search, JSONB, and cascade delete.
 */
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "spring.flyway.enabled=true"
})
@ActiveProfiles("tc")
@Tag("testcontainers")
@Testcontainers(disabledWithoutDocker = true)
class PostgresVaultSearchContainerTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private ClipItemRepository clipItemRepository;

    @Autowired
    private ClipAttachmentRepository attachmentRepository;

    @Autowired
    private ClipVaultService clipVaultService;

    @Autowired
    private ForgottenLinkWatchdog watchdog;

    @MockitoBean
    private StringRedisTemplate redisTemplate;

    @BeforeEach
    void cleanDatabase() {
        attachmentRepository.deleteAll();
        clipItemRepository.deleteAll();
    }

    @Test
    void supportsHybridTsvectorAndEscapedIlikeSearchWithUserIsolation() {
        Instant now = Instant.now();
        ClipItem olderPinned = saveClip(
                101L,
                ClipContentType.COMMAND,
                "docker compose up -d",
                ClipStatus.UNOPENED,
                true,
                false,
                Map.of("lineCount", 1),
                now.minus(3, ChronoUnit.HOURS)
        );
        ClipItem javaJob = saveClip(
                101L,
                ClipContentType.URL,
                "https://www.linkedin.com/jobs/view/9988",
                ClipStatus.UNOPENED,
                false,
                false,
                Map.of(
                        "title", "Java Spring Boot Engineer",
                        "domain", "linkedin.com",
                        "description", "Applying distributed messaging patterns in production",
                        "tags", List.of("Job")
                ),
                now.minus(1, ChronoUnit.HOURS)
        );
        ClipItem wildcardItem = saveClip(
                101L,
                ClipContentType.TEXT,
                "Need 100%_test coverage before release",
                ClipStatus.OPENED,
                false,
                false,
                Map.of(),
                now.minus(30, ChronoUnit.MINUTES)
        );
        saveClip(
                202L,
                ClipContentType.URL,
                "https://example.com/private-other-user",
                ClipStatus.UNOPENED,
                true,
                true,
                Map.of("title", "Java Architect Secret"),
                now
        );

        // Pinned comes first, and user 202's item is completely excluded
        PageResponse<ClipResponse> allForUser101 = clipVaultService.listClips(
                101L, null, null, null, null, null, 0, 20
        );
        assertEquals(3, allForUser101.totalElements());
        assertEquals(olderPinned.getClipUuid(), allForUser101.content().get(0).clipUuid());

        // Partial substring ILIKE on JSONB metadata->>'title' ("jav" -> "Java Spring Boot Engineer")
        PageResponse<ClipResponse> partialTitle = clipVaultService.listClips(
                101L, null, null, null, null, "jav", 0, 20
        );
        assertEquals(1, partialTitle.totalElements());
        assertEquals(javaJob.getClipUuid(), partialTitle.content().get(0).clipUuid());

        // English stemmed tsvector query ("applied" matches "Applying" inside metadata->>'description')
        PageResponse<ClipResponse> stemmedFullText = clipVaultService.listClips(
                101L, null, null, null, null, "applied", 0, 20
        );
        assertEquals(1, stemmedFullText.totalElements());
        assertEquals(javaJob.getClipUuid(), stemmedFullText.content().get(0).clipUuid());

        // Escaped ILIKE wildcards ("100%_") match literal string without matching unrelated clips
        PageResponse<ClipResponse> escapedWildcard = clipVaultService.listClips(
                101L, null, null, null, null, "100%_", 0, 20
        );
        assertEquals(1, escapedWildcard.totalElements());
        assertEquals(wildcardItem.getClipUuid(), escapedWildcard.content().get(0).clipUuid());
    }

    @Test
    void runsWatchdogQueryAndCascadesAttachmentDeleteOnRealPostgres() {
        Instant oldTime = Instant.now().minus(26, ChronoUnit.HOURS);
        ClipItem staleUrl = saveClip(
                303L,
                ClipContentType.URL,
                "https://spring.io/guides",
                ClipStatus.UNOPENED,
                false,
                false,
                Map.of("domain", "spring.io"),
                oldTime
        );
        ClipItem imageClip = saveClip(
                303L,
                ClipContentType.IMAGE,
                "/api/v1/clips/img/image",
                ClipStatus.UNOPENED,
                false,
                false,
                Map.of("mimeType", "image/png"),
                oldTime
        );
        attachmentRepository.save(ClipAttachment.builder()
                .clipUuid(imageClip.getClipUuid())
                .userId(303L)
                .mimeType("image/png")
                .sizeBytes(4)
                .data(new byte[]{1, 2, 3, 4})
                .build());

        assertEquals(1, watchdog.flagOverdueLinks());
        assertEquals(0, watchdog.flagOverdueLinks());
        assertTrue(clipItemRepository.findByClipUuid(staleUrl.getClipUuid()).orElseThrow().isOverdue());

        clipVaultService.deleteClip(imageClip.getClipUuid(), 303L);
        assertFalse(clipItemRepository.existsByClipUuid(imageClip.getClipUuid()));
        assertFalse(attachmentRepository.existsById(imageClip.getClipUuid()));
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
                .sourceDeviceUuid("dev-tc")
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
}
