package com.clipbridge.sync.clip;

import com.clipbridge.sync.clip.dto.ClipContentType;
import com.clipbridge.sync.clip.dto.ClipPushMessage;
import com.clipbridge.sync.security.DeviceRevocationStore;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies real Redis 7 bounded FIFO offline queue, 7-day TTL, drain, and revocation/presence keys.
 */
@SpringBootTest(properties = {
        "spring.flyway.enabled=true",
        "clipbridge.redis.pubsub.enabled=false"
})
@ActiveProfiles("tc")
@Tag("testcontainers")
@Testcontainers(disabledWithoutDocker = true)
class RedisOfflineQueueContainerTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void registerRedisProps(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Autowired
    private OfflineQueueService offlineQueueService;

    @Autowired
    private DeviceRevocationStore revocationStore;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @MockitoBean
    private KafkaAdmin kafkaAdmin;

    @Test
    void enforcesBoundedFifoQueueAndSevenDayTtlInRealRedis() {
        String deviceUuid = "tc-laptop-" + UUID.randomUUID();
        String queueKey = OfflineQueueService.QUEUE_KEY_PREFIX + deviceUuid;

        for (int i = 0; i < 105; i++) {
            offlineQueueService.enqueue(deviceUuid, new ClipPushMessage(
                    UUID.randomUUID(),
                    1L,
                    "mobile-1",
                    "Pixel PWA",
                    deviceUuid,
                    ClipContentType.TEXT,
                    "msg-" + i,
                    "hash-" + i,
                    "UNOPENED",
                    Map.of(),
                    Instant.now()
            ));
        }

        // LTRIM -100 -1 caps the list at 100 latest items and assigns 7-day TTL
        assertEquals(100L, redisTemplate.opsForList().size(queueKey));
        Long ttlSeconds = redisTemplate.getExpire(queueKey, TimeUnit.SECONDS);
        assertTrue(ttlSeconds != null && ttlSeconds > Duration.ofDays(6).toSeconds());

        List<ClipPushMessage> drained = offlineQueueService.drain(deviceUuid);
        assertEquals(100, drained.size());
        assertEquals("msg-5", drained.get(0).rawContent());
        assertEquals("msg-104", drained.get(99).rawContent());
        assertEquals(0L, redisTemplate.opsForList().size(queueKey));
    }

    @Test
    void tracksOnlinePresenceAndInstantRevocationInRealRedis() {
        String deviceUuid = "tc-phone-" + UUID.randomUUID();

        revocationStore.markOnline(deviceUuid, Duration.ofSeconds(30));
        assertTrue(revocationStore.isOnline(deviceUuid));
        assertFalse(revocationStore.isRevoked(deviceUuid));

        revocationStore.markRevoked(deviceUuid, Duration.ofDays(30));
        assertTrue(revocationStore.isRevoked(deviceUuid));
        assertFalse(revocationStore.isOnline(deviceUuid));

        revocationStore.clearRevoked(deviceUuid);
        assertFalse(revocationStore.isRevoked(deviceUuid));
    }
}
