package com.clipbridge.vault.clip.dto;

import com.clipbridge.vault.clip.ClipItem;
import com.clipbridge.vault.clip.ClipStatus;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Real-time clip update payload published over Redis Pub/Sub (user:clips:{userId}).
 */
public record ClipUpdateEvent(
        String eventType,
        UUID clipUuid,
        Long userId,
        ClipStatus status,
        @JsonProperty("isPinned") boolean pinned,
        @JsonProperty("isOverdue") boolean overdue,
        Map<String, Object> metadata,
        Instant openedAt
) {

    public static ClipUpdateEvent fromItem(String eventType, ClipItem item) {
        return new ClipUpdateEvent(
                eventType,
                item.getClipUuid(),
                item.getUserId(),
                item.getStatus(),
                item.isPinned(),
                item.isOverdue(),
                item.getMetadata(),
                item.getOpenedAt()
        );
    }

    public static ClipUpdateEvent deleted(UUID clipUuid, Long userId) {
        return new ClipUpdateEvent(
                "DELETED",
                clipUuid,
                userId,
                null,
                false,
                false,
                null,
                null
        );
    }
}
