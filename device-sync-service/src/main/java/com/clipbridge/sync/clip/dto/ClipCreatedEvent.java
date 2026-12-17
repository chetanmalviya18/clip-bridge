package com.clipbridge.sync.clip.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Durable event published to Kafka topic clip.events for clip-vault-service ingestion.
 */
public record ClipCreatedEvent(
        UUID clipUuid,
        Long userId,
        String sourceDeviceUuid,
        String targetDeviceUuid,
        ClipContentType contentType,
        String rawContent,
        String contentHash,
        Map<String, Object> metadata,
        Instant createdAt
) {
}
