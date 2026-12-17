package com.clipbridge.vault.clip.dto;

import com.clipbridge.vault.clip.ClipContentType;
import com.clipbridge.vault.clip.ClipStatus;

/**
 * User-scoped query criteria for filtering and searching persistent clips.
 */
public record ClipSearchFilter(
        Long userId,
        ClipStatus status,
        ClipContentType type,
        Boolean isOverdue,
        Boolean isPinned,
        String query
) {
}
