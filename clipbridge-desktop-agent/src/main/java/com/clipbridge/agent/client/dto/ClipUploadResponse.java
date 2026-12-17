package com.clipbridge.agent.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.UUID;

/**
 * Response returned by POST /api/v1/clips/upload.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ClipUploadResponse(
        UUID clipUuid,
        boolean deduplicated,
        String imageUrl
) {
}
