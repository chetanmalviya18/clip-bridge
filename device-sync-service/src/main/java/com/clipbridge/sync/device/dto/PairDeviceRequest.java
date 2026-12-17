package com.clipbridge.sync.device.dto;

import com.clipbridge.sync.device.DeviceType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Request body for pairing a new device using a 6-digit code.
 */
public record PairDeviceRequest(
        @NotBlank(message = "Pairing code is required")
        @Pattern(regexp = "^\\d{6}$", message = "Pairing code must be exactly 6 digits")
        String pairingCode,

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
