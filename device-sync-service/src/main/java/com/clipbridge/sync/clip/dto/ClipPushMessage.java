package com.clipbridge.sync.clip.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Real-time STOMP payload delivered to /user/queue/clips and persisted in offline catch-up queues.
 */
public record ClipPushMessage(
        UUID clipUuid,
        Long userId,
        String sourceDeviceUuid,
        String sourceDeviceName,
        String targetDeviceUuid,
        ClipContentType contentType,
        String rawContent,
        String contentHash,
        String status,
        Map<String, Object> metadata,
        Instant createdAt
) {
}
