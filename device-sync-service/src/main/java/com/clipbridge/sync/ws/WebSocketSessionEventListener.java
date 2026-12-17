package com.clipbridge.sync.ws;

import com.clipbridge.sync.clip.OfflineQueueService;
import com.clipbridge.sync.clip.dto.ClipPushMessage;
import com.clipbridge.sync.device.RegisteredDeviceRepository;
import com.clipbridge.sync.security.DeviceRevocationStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import org.springframework.web.socket.messaging.SessionSubscribeEvent;

import java.time.Instant;
import java.util.List;

/**
 * Coordinates Redis presence, PostgreSQL last_seen_at updates, and offline queue drain across STOMP lifecycle events.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class WebSocketSessionEventListener {

    private static final String CLIPS_SUBSCRIPTION_DEST = "/user/queue/clips";
    private static final String USER_CLIPS_DEST = "/queue/clips";

    private final WebSocketSessionRegistry sessionRegistry;
    private final DeviceRevocationStore revocationStore;
    private final RegisteredDeviceRepository deviceRepository;
    private final OfflineQueueService offlineQueueService;
    private final SimpMessagingTemplate messagingTemplate;

    @EventListener
    public void handleSessionConnected(SessionConnectedEvent event) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
        if (!(accessor.getUser() instanceof StompDevicePrincipal devicePrincipal)) {
            return;
        }
        sessionRegistry.register(accessor.getSessionId(), devicePrincipal);
        revocationStore.markOnline(devicePrincipal.deviceUuid(), StompHeartbeatController.PRESENCE_TTL);
        updateLastSeenSafely(devicePrincipal.deviceUuid());
    }

    @EventListener
    public void handleSessionSubscribe(SessionSubscribeEvent event) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
        if (!CLIPS_SUBSCRIPTION_DEST.equals(accessor.getDestination())) {
            return;
        }
        if (!(accessor.getUser() instanceof StompDevicePrincipal devicePrincipal)) {
            return;
        }
        List<ClipPushMessage> queued = offlineQueueService.drain(devicePrincipal.deviceUuid());
        for (ClipPushMessage msg : queued) {
            messagingTemplate.convertAndSendToUser(devicePrincipal.deviceUuid(), USER_CLIPS_DEST, msg);
        }
    }

    @EventListener
    public void handleSessionDisconnect(SessionDisconnectEvent event) {
        sessionRegistry.unregister(event.getSessionId()).ifPresent(devicePrincipal -> {
            revocationStore.markOffline(devicePrincipal.deviceUuid());
            updateLastSeenSafely(devicePrincipal.deviceUuid());
        });
    }

    private void updateLastSeenSafely(String deviceUuid) {
        try {
            deviceRepository.updateLastSeenAt(deviceUuid, Instant.now());
        } catch (Exception ex) {
            log.warn("Failed to update last_seen_at for device {}", deviceUuid, ex);
        }
    }
}
