package com.clipbridge.vault.clip.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotNull;

/**
 * Request body for pinning or unpinning a clip item.
 */
public record UpdateClipPinRequest(
        @JsonAlias("isPinned")
        @NotNull(message = "pinned is required")
        Boolean pinned
) {
}
