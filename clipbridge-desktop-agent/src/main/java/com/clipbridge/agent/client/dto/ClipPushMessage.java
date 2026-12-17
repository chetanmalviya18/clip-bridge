package com.clipbridge.agent.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Incoming STOMP /user/queue/clips message delivered by device-sync-service.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ClipPushMessage(
        UUID clipUuid,
        Long userId,
        String sourceDeviceUuid,
        String sourceDeviceName,
        String targetDeviceUuid,
        String contentType,
        String rawContent,
        String contentHash,
        String status,
        Map<String, Object> metadata,
        Instant createdAt
) {
}
