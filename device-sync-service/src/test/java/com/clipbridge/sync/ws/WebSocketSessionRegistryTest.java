package com.clipbridge.sync.ws;

import com.clipbridge.sync.security.ClipBridgePrincipal;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebSocketSessionRegistryTest {

    @Test
    void keepsDeviceOnlineAcrossMultipleTabsUntilLastDisconnects() {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry();
        StompDevicePrincipal principal = new StompDevicePrincipal(
                new ClipBridgePrincipal(10L, "alice@example.com", "dev-web-1", "WEB_PWA", "DEVICE")
        );

        registry.register("sess-1", principal);
        registry.register("sess-2", principal);

        assertEquals(Set.of("dev-web-1"), registry.getOnlineDeviceUuids(10L));
        assertTrue(registry.unregister("sess-1").isEmpty());
        assertEquals(Set.of("dev-web-1"), registry.getOnlineDeviceUuids(10L));

        assertTrue(registry.unregister("sess-2").isPresent());
        assertTrue(registry.getOnlineDeviceUuids(10L).isEmpty());
    }
}
