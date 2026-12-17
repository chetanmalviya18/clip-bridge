package com.clipbridge.vault.clip.dto;

import com.clipbridge.vault.clip.ClipContentType;
import com.clipbridge.vault.clip.ClipItem;
import com.clipbridge.vault.clip.ClipStatus;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Serialized clipboard vault item returned by ClipVaultController.
 */
public record ClipResponse(
        UUID clipUuid,
        Long userId,
        String sourceDeviceUuid,
        String targetDeviceUuid,
        ClipContentType contentType,
        String rawContent,
        String contentHash,
        ClipStatus status,
        @JsonProperty("isPinned") boolean pinned,
        @JsonProperty("isOverdue") boolean overdue,
        Map<String, Object> metadata,
        Instant createdAt,
        Instant openedAt
) {

    public static ClipResponse fromItem(ClipItem item) {
        return new ClipResponse(
                item.getClipUuid(),
                item.getUserId(),
                item.getSourceDeviceUuid(),
                item.getTargetDeviceUuid(),
                item.getContentType(),
                item.getRawContent(),
                item.getContentHash(),
                item.getStatus(),
                item.isPinned(),
                item.isOverdue(),
                item.getMetadata(),
                item.getCreatedAt(),
                item.getOpenedAt()
        );
    }
}
