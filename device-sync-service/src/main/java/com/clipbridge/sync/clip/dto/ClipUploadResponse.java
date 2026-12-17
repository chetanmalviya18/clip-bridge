package com.clipbridge.sync.clip.dto;

import java.util.UUID;

/**
 * Response returned by POST /api/v1/clips/upload.
 */
public record ClipUploadResponse(
        UUID clipUuid,
        boolean deduplicated,
        String imageUrl
) {
}
