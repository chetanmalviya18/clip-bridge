package com.clipbridge.sync.clip;

import com.clipbridge.sync.clip.dto.ClipPushMessage;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Bounded 7-day Redis list queue holding missed clips for offline devices.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class OfflineQueueService {

    static final String QUEUE_KEY_PREFIX = "offline:queue:";
    static final int MAX_QUEUE_SIZE = 100;
    static final Duration QUEUE_TTL = Duration.ofDays(7);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public void enqueue(String deviceUuid, ClipPushMessage message) {
        if (deviceUuid == null || deviceUuid.isBlank() || message == null) {
            return;
        }
        try {
            String json = objectMapper.writeValueAsString(message);
            String key = QUEUE_KEY_PREFIX + deviceUuid;
            ListOperations<String, String> listOps = redisTemplate.opsForList();
            listOps.rightPush(key, json);
            listOps.trim(key, -MAX_QUEUE_SIZE, -1);
            redisTemplate.expire(key, QUEUE_TTL);
        } catch (JsonProcessingException ex) {
            log.warn("Failed to serialize clip {} for offline queue of device {}",
                    message.clipUuid(), deviceUuid, ex);
        }
    }

    public List<ClipPushMessage> drain(String deviceUuid) {
        if (deviceUuid == null || deviceUuid.isBlank()) {
            return List.of();
        }
        String key = QUEUE_KEY_PREFIX + deviceUuid;
        ListOperations<String, String> listOps = redisTemplate.opsForList();
        List<ClipPushMessage> drained = new ArrayList<>();

        for (int i = 0; i < MAX_QUEUE_SIZE + 10; i++) {
            String json = listOps.leftPop(key);
            if (json == null) {
                break;
            }
            try {
                drained.add(objectMapper.readValue(json, ClipPushMessage.class));
            } catch (JsonProcessingException ex) {
                log.warn("Skipping malformed offline clip entry for device {}", deviceUuid, ex);
            }
        }
        return drained;
    }
}
