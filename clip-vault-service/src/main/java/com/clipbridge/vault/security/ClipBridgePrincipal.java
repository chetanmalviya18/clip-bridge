package com.clipbridge.vault.security;

/**
 * Authenticated user or paired-device identity extracted from a validated JWT.
 */
public record ClipBridgePrincipal(
        Long userId,
        String email,
        String deviceUuid,
        String deviceType,
        String tokenType
) {
}
