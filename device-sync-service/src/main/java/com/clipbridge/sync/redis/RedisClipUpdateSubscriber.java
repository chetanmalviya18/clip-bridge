package com.clipbridge.sync.redis;

import com.clipbridge.sync.ws.WebSocketSessionRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * Forwards Redis Pub/Sub events on user:clips:{userId} to online STOMP sessions via /user/queue/updates.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class RedisClipUpdateSubscriber implements MessageListener {

    private static final String CHANNEL_PREFIX = "user:clips:";
    private static final String USER_UPDATES_DEST = "/queue/updates";

    private final WebSocketSessionRegistry sessionRegistry;
    private final SimpMessagingTemplate messagingTemplate;
    private final ObjectMapper objectMapper;

    @Override
    public void onMessage(Message message, byte[] pattern) {
        String channel = new String(message.getChannel(), StandardCharsets.UTF_8);
        if (!channel.startsWith(CHANNEL_PREFIX)) {
            return;
        }

        Long userId;
        try {
            userId = Long.parseLong(channel.substring(CHANNEL_PREFIX.length()));
        } catch (NumberFormatException ex) {
            log.warn("Ignoring Redis clip update on malformed channel: {}", channel);
            return;
        }

        Set<String> onlineDevices = sessionRegistry.getOnlineDeviceUuids(userId);
        if (onlineDevices.isEmpty()) {
            return;
        }

        JsonNode payload;
        try {
            payload = objectMapper.readTree(message.getBody());
        } catch (Exception ex) {
            log.warn("Ignoring malformed Redis clip update JSON for user {}", userId, ex);
            return;
        }

        for (String deviceUuid : onlineDevices) {
            messagingTemplate.convertAndSendToUser(deviceUuid, USER_UPDATES_DEST, payload);
        }
    }
}
