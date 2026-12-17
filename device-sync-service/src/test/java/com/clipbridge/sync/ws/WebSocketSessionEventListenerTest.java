package com.clipbridge.sync.ws;

import com.clipbridge.sync.clip.OfflineQueueService;
import com.clipbridge.sync.clip.dto.ClipContentType;
import com.clipbridge.sync.clip.dto.ClipPushMessage;
import com.clipbridge.sync.device.RegisteredDeviceRepository;
import com.clipbridge.sync.security.ClipBridgePrincipal;
import com.clipbridge.sync.security.DeviceRevocationStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import org.springframework.web.socket.messaging.SessionSubscribeEvent;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WebSocketSessionEventListenerTest {

    @Mock
    private DeviceRevocationStore revocationStore;

    @Mock
    private RegisteredDeviceRepository deviceRepository;

    @Mock
    private OfflineQueueService offlineQueueService;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    private WebSocketSessionRegistry sessionRegistry;
    private WebSocketSessionEventListener listener;
    private StompDevicePrincipal principal;

    @BeforeEach
    void setUp() {
        sessionRegistry = new WebSocketSessionRegistry();
        listener = new WebSocketSessionEventListener(
                sessionRegistry,
                revocationStore,
                deviceRepository,
                offlineQueueService,
                messagingTemplate
        );
        principal = new StompDevicePrincipal(
                new ClipBridgePrincipal(42L, "alice@example.com", "dev-win-1", "DESKTOP_AGENT", "DEVICE")
        );
    }

    @Test
    void connectedMarksOnlineAndDisconnectMarksOfflineOnLastSession() {
        StompHeaderAccessor connAcc = StompHeaderAccessor.create(StompCommand.CONNECTED);
        connAcc.setSessionId("s1");
        connAcc.setUser(principal);
        Message<byte[]> connMsg = MessageBuilder.createMessage(new byte[0], connAcc.getMessageHeaders());

        listener.handleSessionConnected(new SessionConnectedEvent(this, connMsg, principal));

        verify(revocationStore).markOnline("dev-win-1", Duration.ofSeconds(30));
        verify(deviceRepository).updateLastSeenAt(eq("dev-win-1"), any(Instant.class));

        StompHeaderAccessor discAcc = StompHeaderAccessor.create(StompCommand.DISCONNECT);
        discAcc.setSessionId("s1");
        discAcc.setUser(principal);
        Message<byte[]> discMsg = MessageBuilder.createMessage(new byte[0], discAcc.getMessageHeaders());

        listener.handleSessionDisconnect(new SessionDisconnectEvent(this, discMsg, "s1", CloseStatus.NORMAL, principal));

        verify(revocationStore).markOffline("dev-win-1");
    }

    @Test
    void subscribeToClipsDrainsOfflineQueueFifo() {
        ClipPushMessage clip = new ClipPushMessage(
                UUID.randomUUID(), 42L, "dev-phone", "Phone", null,
                ClipContentType.URL, "https://example.com", "h", "UNOPENED", Map.of(), Instant.now()
        );
        when(offlineQueueService.drain("dev-win-1")).thenReturn(List.of(clip));

        StompHeaderAccessor subClips = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        subClips.setDestination("/user/queue/clips");
        subClips.setUser(principal);
        listener.handleSessionSubscribe(new SessionSubscribeEvent(
                this, MessageBuilder.createMessage(new byte[0], subClips.getMessageHeaders()), principal
        ));

        verify(messagingTemplate).convertAndSendToUser("dev-win-1", "/queue/clips", clip);

        StompHeaderAccessor subOther = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        subOther.setDestination("/user/queue/updates");
        subOther.setUser(principal);
        listener.handleSessionSubscribe(new SessionSubscribeEvent(
                this, MessageBuilder.createMessage(new byte[0], subOther.getMessageHeaders()), principal
        ));

        verifyNoInteractions(revocationStore);
    }
}
