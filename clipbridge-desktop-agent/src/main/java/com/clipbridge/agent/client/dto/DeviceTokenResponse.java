package com.clipbridge.agent.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Response from POST /api/v1/devices/pair containing the long-lived device JWT.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DeviceTokenResponse(
        String deviceToken,
        String deviceUuid,
        Long userId,
        String deviceName,
        String deviceType
) {
}
