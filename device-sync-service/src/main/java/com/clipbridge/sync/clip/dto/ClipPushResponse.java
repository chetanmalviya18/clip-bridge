package com.clipbridge.sync.clip.dto;

import java.util.UUID;

/**
 * Response returned by POST /api/v1/clips/push.
 */
public record ClipPushResponse(
        UUID clipUuid,
        boolean deduplicated
) {
}
