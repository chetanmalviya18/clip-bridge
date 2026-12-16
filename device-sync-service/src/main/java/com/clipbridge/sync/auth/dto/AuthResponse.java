package com.clipbridge.sync.auth.dto;

/**
 * Response returned upon successful registration or login.
 */
public record AuthResponse(
        String accessToken,
        UserSummary user
) {
}
