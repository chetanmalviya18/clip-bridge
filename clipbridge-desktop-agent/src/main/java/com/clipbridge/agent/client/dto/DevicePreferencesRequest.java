package com.clipbridge.agent.client.dto;

/**
 * Request payload for PATCH /api/v1/devices/{deviceUuid}/preferences.
 */
public record DevicePreferencesRequest(
        boolean autoCopyEnabled,
        boolean autoOpenUrls
) {
}
