package com.clipbridge.sync.security;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Redis-backed store for revoked device tokens and live device presence lookups.
 */
@Component
@RequiredArgsConstructor
public class DeviceRevocationStore {

    private static final String REVOKED_KEY_PREFIX = "revoked:device:";
    private static final String ONLINE_KEY_PREFIX = "online:device:";

    private final StringRedisTemplate redisTemplate;

    public boolean isRevoked(String deviceUuid) {
        if (deviceUuid == null || deviceUuid.isBlank()) {
            return false;
        }
        return Boolean.TRUE.equals(redisTemplate.hasKey(REVOKED_KEY_PREFIX + deviceUuid));
    }

    public void markRevoked(String deviceUuid, Duration ttl) {
        redisTemplate.opsForValue().set(REVOKED_KEY_PREFIX + deviceUuid, "1", ttl);
        markOffline(deviceUuid);
    }

    public void clearRevoked(String deviceUuid) {
        redisTemplate.delete(REVOKED_KEY_PREFIX + deviceUuid);
    }

    public void markOnline(String deviceUuid, Duration ttl) {
        if (deviceUuid != null && !deviceUuid.isBlank()) {
            redisTemplate.opsForValue().set(ONLINE_KEY_PREFIX + deviceUuid, "1", ttl);
        }
    }

    public void markOffline(String deviceUuid) {
        if (deviceUuid != null && !deviceUuid.isBlank()) {
            redisTemplate.delete(ONLINE_KEY_PREFIX + deviceUuid);
        }
    }

    public boolean isOnline(String deviceUuid) {
        if (deviceUuid == null || deviceUuid.isBlank()) {
            return false;
        }
        return Boolean.TRUE.equals(redisTemplate.hasKey(ONLINE_KEY_PREFIX + deviceUuid));
    }
}
