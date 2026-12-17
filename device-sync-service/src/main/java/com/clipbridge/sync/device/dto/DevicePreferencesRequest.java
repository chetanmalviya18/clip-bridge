package com.clipbridge.sync.device.dto;

import jakarta.validation.constraints.NotNull;

/**
 * Request body for updating per-device clipboard automation preferences.
 */
public record DevicePreferencesRequest(
        @NotNull(message = "autoCopyEnabled is required")
        Boolean autoCopyEnabled,

        @NotNull(message = "autoOpenUrls is required")
        Boolean autoOpenUrls
) {
}
