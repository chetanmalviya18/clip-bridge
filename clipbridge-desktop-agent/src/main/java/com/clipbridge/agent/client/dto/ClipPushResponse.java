package com.clipbridge.agent.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.UUID;

/**
 * Response returned by POST /api/v1/clips/push.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ClipPushResponse(
        UUID clipUuid,
        boolean deduplicated
) {
}
