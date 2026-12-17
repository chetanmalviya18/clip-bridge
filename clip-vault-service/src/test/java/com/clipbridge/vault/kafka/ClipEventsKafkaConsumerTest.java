package com.clipbridge.vault.kafka;

import com.clipbridge.vault.clip.ClipContentType;
import com.clipbridge.vault.clip.ClipItem;
import com.clipbridge.vault.clip.ClipPersistenceService;
import com.clipbridge.vault.enrichment.UrlEnrichmentService;
import com.clipbridge.vault.kafka.dto.ClipCreatedEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ClipEventsKafkaConsumerTest {

    @Mock
    private ClipPersistenceService clipPersistenceService;

    @Mock
    private UrlEnrichmentService urlEnrichmentService;

    private ClipEventsKafkaConsumer consumer;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        consumer = new ClipEventsKafkaConsumer(objectMapper, clipPersistenceService, urlEnrichmentService);
    }

    @Test
    void parsesValidCommandEventAndSkipsUrlEnrichment() {
        UUID clipUuid = UUID.randomUUID();
        String payload = """
                {
                  "clipUuid": "%s",
                  "userId": 10,
                  "sourceDeviceUuid": "dev-1",
                  "contentType": "TEXT",
                  "rawContent": "git status",
                  "contentHash": "abc123",
                  "createdAt": "2026-12-17T08:00:00Z"
                }
                """.formatted(clipUuid);

        when(clipPersistenceService.persistIfAbsent(any(ClipCreatedEvent.class)))
                .thenReturn(Optional.of(ClipItem.builder()
                        .clipUuid(clipUuid)
                        .userId(10L)
                        .contentType(ClipContentType.COMMAND)
                        .build()));

        consumer.onMessage(payload);

        verify(clipPersistenceService).persistIfAbsent(any(ClipCreatedEvent.class));
        verify(urlEnrichmentService, never()).enrichAsync(any());
    }

    @Test
    void triggersAsyncEnrichmentForPersistedUrlClip() {
        UUID clipUuid = UUID.randomUUID();
        String payload = """
                {
                  "clipUuid": "%s",
                  "userId": 10,
                  "sourceDeviceUuid": "dev-1",
                  "contentType": "URL",
                  "rawContent": "https://spring.io",
                  "contentHash": "def456",
                  "createdAt": "2026-12-17T08:00:00Z"
                }
                """.formatted(clipUuid);

        when(clipPersistenceService.persistIfAbsent(any(ClipCreatedEvent.class)))
                .thenReturn(Optional.of(ClipItem.builder()
                        .clipUuid(clipUuid)
                        .userId(10L)
                        .contentType(ClipContentType.URL)
                        .build()));

        consumer.onMessage(payload);

        verify(urlEnrichmentService).enrichAsync(clipUuid);
    }

    @Test
    void throwsOnMalformedJsonForErrorHandlerRetryAndSkip() {
        assertThrows(IllegalArgumentException.class, () -> consumer.onMessage("{broken-json"));
        verifyNoInteractions(clipPersistenceService);
    }

    @Test
    void createsKafkaErrorHandlerBean() {
        KafkaConsumerConfig config = new KafkaConsumerConfig();
        assertNotNull(config.kafkaErrorHandler());
    }
}
