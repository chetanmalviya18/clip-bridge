package com.clipbridge.sync.clip.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Request body for pushing text, URL, code, or command clips via REST.
 */
public record PushClipRequest(
        @NotBlank(message = "Content must not be blank")
        String content,
        ClipContentType contentType,
        String targetDeviceUuid
) {
}
