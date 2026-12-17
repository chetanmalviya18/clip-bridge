package com.clipbridge.vault.clip;

import com.clipbridge.vault.clip.dto.ClipUpdateEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Publishes clip enrichment, lifecycle, overdue, and deletion updates to Redis Pub/Sub.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class RedisClipUpdatePublisher {

    private static final String CHANNEL_PREFIX = "user:clips:";

    private final StringRedisTemplate stringRedisTemplate;
    private final ObjectMapper objectMapper;

    public void publish(ClipUpdateEvent event) {
        if (event == null || event.userId() == null) {
            return;
        }
        try {
            String json = objectMapper.writeValueAsString(event);
            stringRedisTemplate.convertAndSend(CHANNEL_PREFIX + event.userId(), json);
        } catch (JsonProcessingException ex) {
            log.warn("Failed to serialize ClipUpdateEvent clipUuid={}", event.clipUuid(), ex);
        } catch (Exception ex) {
            log.warn("Failed to publish ClipUpdateEvent clipUuid={} userId={}", event.clipUuid(), event.userId(), ex);
        }
    }
}
