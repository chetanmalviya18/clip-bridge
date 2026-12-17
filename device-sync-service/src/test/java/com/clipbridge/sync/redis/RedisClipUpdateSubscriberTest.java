package com.clipbridge.sync.redis;

import com.clipbridge.sync.security.ClipBridgePrincipal;
import com.clipbridge.sync.ws.StompDevicePrincipal;
import com.clipbridge.sync.ws.WebSocketSessionRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.connection.DefaultMessage;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class RedisClipUpdateSubscriberTest {

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    private WebSocketSessionRegistry sessionRegistry;
    private RedisClipUpdateSubscriber subscriber;

    @BeforeEach
    void setUp() {
        sessionRegistry = new WebSocketSessionRegistry();
        subscriber = new RedisClipUpdateSubscriber(sessionRegistry, messagingTemplate, new ObjectMapper());
    }

    @Test
    void forwardsUserChannelUpdateToAllOnlineDevicesOfUser() {
        sessionRegistry.register("s1", new StompDevicePrincipal(
                new ClipBridgePrincipal(42L, "a@b.com", "dev-1", "WEB_PWA", "DEVICE")
        ));
        sessionRegistry.register("s2", new StompDevicePrincipal(
                new ClipBridgePrincipal(42L, "a@b.com", "dev-2", "DESKTOP_AGENT", "DEVICE")
        ));

        byte[] channel = "user:clips:42".getBytes(StandardCharsets.UTF_8);
        byte[] body = "{\"eventType\":\"ENRICHED\",\"clipUuid\":\"123\"}".getBytes(StandardCharsets.UTF_8);

        subscriber.onMessage(new DefaultMessage(channel, body), null);

        ArgumentCaptor<JsonNode> captor = ArgumentCaptor.forClass(JsonNode.class);
        verify(messagingTemplate).convertAndSendToUser(eq("dev-1"), eq("/queue/updates"), captor.capture());
        verify(messagingTemplate).convertAndSendToUser(eq("dev-2"), eq("/queue/updates"), captor.capture());
        assertEquals("ENRICHED", captor.getValue().get("eventType").asText());
    }

    @Test
    void ignoresMalformedChannelOrJsonSafely() {
        sessionRegistry.register("s1", new StompDevicePrincipal(
                new ClipBridgePrincipal(42L, "a@b.com", "dev-1", "WEB_PWA", "DEVICE")
        ));

        subscriber.onMessage(new DefaultMessage(
                "user:clips:notanumber".getBytes(StandardCharsets.UTF_8),
                "{}".getBytes(StandardCharsets.UTF_8)
        ), null);
        subscriber.onMessage(new DefaultMessage(
                "user:clips:42".getBytes(StandardCharsets.UTF_8),
                "{not-json".getBytes(StandardCharsets.UTF_8)
        ), null);

        verifyNoInteractions(messagingTemplate);
    }
}
