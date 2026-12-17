package com.clipbridge.agent.client.dto;

/**
 * Payload submitted to POST /api/v1/devices/pair.
 */
public record PairDeviceRequest(
        String pairingCode,
        String deviceName,
        String deviceType,
        String deviceUuid
) {
}
