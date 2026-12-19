package com.clipbridge.vault.kafka;

import com.clipbridge.vault.clip.ClipContentType;
import com.clipbridge.vault.clip.ClipItem;
import com.clipbridge.vault.clip.ClipItemRepository;
import com.clipbridge.vault.enrichment.UrlEnrichmentService;
import com.clipbridge.vault.kafka.dto.ClipCreatedEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.admin.NewTopic;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;

/**
 * Verifies real Apache Kafka KRaft consumption, poison-pill skipping, and idempotent Postgres persistence.
 */
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=true",
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "spring.flyway.enabled=true"
})
@ActiveProfiles("tc")
@Tag("testcontainers")
@Testcontainers(disabledWithoutDocker = true)
class KafkaClipConsumerContainerTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse("apache/kafka:3.9.0"))
            .withEnv("KAFKA_LISTENERS", "PLAINTEXT://0.0.0.0:9092,BROKER://0.0.0.0:9093,CONTROLLER://localhost:9094");

    @TestConfiguration
    static class KafkaTestTopicConfig {
        @Bean
        NewTopic clipEventsTopic() {
            return TopicBuilder.name("clip.events").partitions(1).replicas(1).build();
        }
    }

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ClipItemRepository clipItemRepository;

    @MockitoBean
    private StringRedisTemplate redisTemplate;

    @MockitoBean
    private UrlEnrichmentService urlEnrichmentService;

    @BeforeEach
    void cleanDatabase() {
        clipItemRepository.deleteAll();
    }

    @Test
    void skipsPoisonPillAndPersistsDuplicateKafkaEventsIdempotently() throws Exception {
        UUID clipUuid = UUID.randomUUID();
        ClipCreatedEvent event = new ClipCreatedEvent(
                clipUuid,
                77L,
                "dev-mobile-1",
                null,
                ClipContentType.TEXT,
                "https://www.linkedin.com/jobs/view/412345",
                "sha256-sample",
                Map.of(),
                Instant.now()
        );
        String json = objectMapper.writeValueAsString(event);

        // 1. Poison-pill malformed payload -> DefaultErrorHandler retries twice & skips without halting
        kafkaTemplate.send("clip.events", "77", "{malformed-json").get();
        // 2. Valid event sent twice -> persisted exactly once
        kafkaTemplate.send("clip.events", "77", json).get();
        kafkaTemplate.send("clip.events", "77", json).get();

        Awaitility.await()
                .atMost(Duration.ofSeconds(25))
                .untilAsserted(() -> {
                    List<ClipItem> items = clipItemRepository.findByUserId(77L);
                    assertEquals(1, items.size());
                    ClipItem saved = items.get(0);
                    assertEquals(clipUuid, saved.getClipUuid());
                    assertEquals(ClipContentType.URL, saved.getContentType());
                    assertEquals("linkedin.com", saved.getMetadata().get("domain"));
                    assertEquals(List.of("Job"), saved.getMetadata().get("tags"));
                });

        verify(urlEnrichmentService).enrichAsync(clipUuid);
    }
}
