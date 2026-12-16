package com.clipbridge.sync.auth.dto;

import com.clipbridge.sync.auth.User;

import java.time.Instant;

/**
 * Public user profile returned alongside tokens and on /auth/me.
 */
public record UserSummary(
        Long id,
        String email,
        String fullName,
        Instant createdAt
) {
    public static UserSummary from(User user) {
        return new UserSummary(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.getCreatedAt()
        );
    }
}
