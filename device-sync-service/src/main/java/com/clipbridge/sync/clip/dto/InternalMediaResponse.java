package com.clipbridge.sync.clip.dto;

import java.util.UUID;

/**
 * Response returned by clip-vault-service /internal/clips/media.
 */
public record InternalMediaResponse(
        UUID clipUuid,
        String imageUrl,
        String mimeType,
        int sizeBytes
) {
}
