package com.clipbridge.sync.device.dto;

import com.clipbridge.sync.device.DeviceType;

/**
 * Response returned when a device is paired or self-registered, carrying its device-scoped JWT.
 */
public record DeviceTokenResponse(
        String deviceToken,
        String deviceUuid,
        Long userId,
        String deviceName,
        DeviceType deviceType
) {
}
