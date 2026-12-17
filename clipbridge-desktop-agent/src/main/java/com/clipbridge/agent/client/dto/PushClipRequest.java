package com.clipbridge.agent.client.dto;

/**
 * Payload submitted to POST /api/v1/clips/push.
 */
public record PushClipRequest(
        String content,
        String contentType,
        String targetDeviceUuid
) {
}
