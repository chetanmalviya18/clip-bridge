package com.clipbridge.vault.clip.dto;

import java.util.UUID;

/**
 * Response returned to device-sync-service after atomically persisting an image clip and attachment.
 */
public record InternalMediaResponse(
        UUID clipUuid,
        String imageUrl,
        String mimeType,
        int sizeBytes
) {
}
