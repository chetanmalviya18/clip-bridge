package com.clipbridge.vault.kafka.dto;

import com.clipbridge.vault.clip.ClipContentType;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Event payload consumed from Kafka topic clip.events emitted by device-sync-service.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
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
