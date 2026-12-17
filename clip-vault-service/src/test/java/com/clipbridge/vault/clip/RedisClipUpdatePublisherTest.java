package com.clipbridge.vault.clip;

import com.clipbridge.vault.clip.dto.ClipUpdateEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class RedisClipUpdatePublisherTest {

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    private RedisClipUpdatePublisher publisher;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        publisher = new RedisClipUpdatePublisher(stringRedisTemplate, objectMapper);
    }

    @Test
    void publishesSerializedUpdateToUserChannel() {
        UUID clipUuid = UUID.randomUUID();
        ClipUpdateEvent event = new ClipUpdateEvent(
                "ENRICHED", clipUuid, 42L, ClipStatus.UNOPENED, false, false,
                Map.of("title", "Spring Boot"), null
        );

        publisher.publish(event);

        ArgumentCaptor<String> jsonCaptor = ArgumentCaptor.forClass(String.class);
        verify(stringRedisTemplate).convertAndSend(eq("user:clips:42"), jsonCaptor.capture());
        String json = jsonCaptor.getValue();
        assertTrue(json.contains("\"eventType\":\"ENRICHED\""));
        assertTrue(json.contains(clipUuid.toString()));
        assertEquals(true, json.contains("\"title\":\"Spring Boot\""));
    }
}
