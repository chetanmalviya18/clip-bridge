package com.clipbridge.sync.device.dto;

import com.clipbridge.sync.device.DeviceType;
import com.clipbridge.sync.device.RegisteredDevice;

import java.time.Instant;

/**
 * Registered device summary enriched with live Redis online presence.
 */
public record DeviceResponse(
        String deviceUuid,
        String deviceName,
        DeviceType deviceType,
        boolean autoCopyEnabled,
        boolean autoOpenUrls,
        boolean online,
        Instant lastSeenAt,
        Instant createdAt
) {
    public static DeviceResponse from(RegisteredDevice device, boolean online) {
        return new DeviceResponse(
                device.getDeviceUuid(),
                device.getDeviceName(),
                device.getDeviceType(),
                device.isAutoCopyEnabled(),
                device.isAutoOpenUrls(),
                online,
                device.getLastSeenAt(),
                device.getCreatedAt()
        );
    }
}
