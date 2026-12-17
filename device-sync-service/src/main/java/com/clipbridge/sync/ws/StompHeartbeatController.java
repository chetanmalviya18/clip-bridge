package com.clipbridge.sync.ws;

import com.clipbridge.sync.security.DeviceRevocationStore;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.stereotype.Controller;

import java.security.Principal;
import java.time.Duration;

/**
 * Handles periodic STOMP client heartbeats to keep Redis device presence alive.
 */
@Controller
@RequiredArgsConstructor
public class StompHeartbeatController {

    public static final Duration PRESENCE_TTL = Duration.ofSeconds(30);

    private final DeviceRevocationStore revocationStore;

    @MessageMapping("/device.heartbeat")
    public void heartbeat(Principal principal) {
        if (principal instanceof StompDevicePrincipal devicePrincipal) {
            revocationStore.markOnline(devicePrincipal.deviceUuid(), PRESENCE_TTL);
        }
    }
}
