package com.clipbridge.vault.security;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Checks Redis revocation state written by device-sync-service upon device deletion.
 */
@Component
@RequiredArgsConstructor
public class DeviceRevocationStore {

    private static final String REVOKED_KEY_PREFIX = "revoked:device:";

    private final StringRedisTemplate redisTemplate;

    public boolean isRevoked(String deviceUuid) {
        if (deviceUuid == null || deviceUuid.isBlank()) {
            return false;
        }
        return Boolean.TRUE.equals(redisTemplate.hasKey(REVOKED_KEY_PREFIX + deviceUuid));
    }
}
