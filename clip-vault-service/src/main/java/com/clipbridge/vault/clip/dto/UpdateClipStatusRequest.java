package com.clipbridge.vault.clip.dto;

import com.clipbridge.vault.clip.ClipStatus;
import jakarta.validation.constraints.NotNull;

/**
 * Request body for transitioning a clip's lifecycle state.
 */
public record UpdateClipStatusRequest(
        @NotNull(message = "status is required")
        ClipStatus status
) {
}
