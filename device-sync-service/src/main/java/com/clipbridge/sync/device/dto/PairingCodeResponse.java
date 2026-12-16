package com.clipbridge.sync.device.dto;

/**
 * Ephemeral 6-digit pairing code response.
 */
public record PairingCodeResponse(
        String pairingCode,
        long expiresInSeconds
) {
}
