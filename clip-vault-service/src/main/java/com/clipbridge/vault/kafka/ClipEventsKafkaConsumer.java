package com.clipbridge.vault.kafka;

import com.clipbridge.vault.clip.ClipContentType;
import com.clipbridge.vault.clip.ClipItem;
import com.clipbridge.vault.clip.ClipPersistenceService;
import com.clipbridge.vault.enrichment.UrlEnrichmentService;
import com.clipbridge.vault.kafka.dto.ClipCreatedEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Consumes clip.events messages from Kafka and delegates idempotent persistence.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ClipEventsKafkaConsumer {

    private final ObjectMapper objectMapper;
    private final ClipPersistenceService clipPersistenceService;
    private final UrlEnrichmentService urlEnrichmentService;

    @KafkaListener(
            topics = "${clipbridge.kafka.topics.clip-events:clip.events}",
            groupId = "${spring.kafka.consumer.group-id:clip-vault-group}"
    )
    public void onMessage(String payload) {
        ClipCreatedEvent event = parseEvent(payload);
        Optional<ClipItem> saved = clipPersistenceService.persistIfAbsent(event);
        saved.ifPresent(item -> {
            log.info(
                    "Ingested clip from Kafka clipUuid={} userId={} type={}",
                    item.getClipUuid(),
                    item.getUserId(),
                    item.getContentType()
            );
            if (item.getContentType() == ClipContentType.URL) {
                urlEnrichmentService.enrichAsync(item.getClipUuid());
            }
        });
    }

    private ClipCreatedEvent parseEvent(String payload) {
        try {
            return objectMapper.readValue(payload, ClipCreatedEvent.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("Malformed ClipCreatedEvent payload", ex);
        }
    }
}
