package com.clipbridge.agent.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Device summary returned by GET /api/v1/devices and PATCH preferences.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DeviceResponse(
        String deviceUuid,
        String deviceName,
        String deviceType,
        boolean autoCopyEnabled,
        boolean autoOpenUrls,
        boolean online
) {
}
