package com.clipbridge.sync.device.dto;

import com.clipbridge.sync.device.DeviceType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Request body for registering the already-authenticated user's current browser/client device.
 */
public record RegisterCurrentDeviceRequest(
        @NotBlank(message = "Device name is required")
        @Size(max = 100, message = "Device name must not exceed 100 characters")
        String deviceName,

        @NotNull(message = "Device type is required")
        DeviceType deviceType,

        @NotBlank(message = "Device UUID is required")
        @Size(max = 64, message = "Device UUID must not exceed 64 characters")
        String deviceUuid
) {
}
