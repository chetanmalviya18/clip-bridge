package com.clipbridge.sync.ws;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Tracks active STOMP WebSocket sessions per user and deviceUuid to support multi-tab safety.
 */
@Component
public class WebSocketSessionRegistry {

    private final ConcurrentHashMap<String, StompDevicePrincipal> sessionPrincipals = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AtomicInteger> deviceSessionCounts = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Set<String>> userDevices = new ConcurrentHashMap<>();

    public void register(String sessionId, StompDevicePrincipal principal) {
        if (sessionId == null || principal == null || principal.deviceUuid() == null) {
            return;
        }
        StompDevicePrincipal previous = sessionPrincipals.putIfAbsent(sessionId, principal);
        if (previous != null) {
            return;
        }
        deviceSessionCounts
                .computeIfAbsent(principal.deviceUuid(), ignored -> new AtomicInteger(0))
                .incrementAndGet();
        userDevices
                .computeIfAbsent(principal.userId(), ignored -> ConcurrentHashMap.newKeySet())
                .add(principal.deviceUuid());
    }

    /**
     * Unregisters a STOMP session and returns its principal only when the last session for that device closes.
     */
    public Optional<StompDevicePrincipal> unregister(String sessionId) {
        if (sessionId == null) {
            return Optional.empty();
        }
        StompDevicePrincipal removed = sessionPrincipals.remove(sessionId);
        if (removed == null) {
            return Optional.empty();
        }

        String deviceUuid = removed.deviceUuid();
        AtomicInteger counter = deviceSessionCounts.get(deviceUuid);
        if (counter != null && counter.decrementAndGet() <= 0) {
            deviceSessionCounts.remove(deviceUuid, counter);
            Set<String> devices = userDevices.get(removed.userId());
            if (devices != null) {
                devices.remove(deviceUuid);
                if (devices.isEmpty()) {
                    userDevices.remove(removed.userId(), devices);
                }
            }
            return Optional.of(removed);
        }
        return Optional.empty();
    }

    public Set<String> getOnlineDeviceUuids(Long userId) {
        Set<String> devices = userDevices.get(userId);
        return devices == null ? Set.of() : Set.copyOf(devices);
    }
}
