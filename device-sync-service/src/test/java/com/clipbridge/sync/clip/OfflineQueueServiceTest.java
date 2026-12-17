package com.clipbridge.sync.clip;

import com.clipbridge.sync.clip.dto.ClipContentType;
import com.clipbridge.sync.clip.dto.ClipPushMessage;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OfflineQueueServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ListOperations<String, String> listOps;

    private ObjectMapper objectMapper;
    private OfflineQueueService service;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        when(redisTemplate.opsForList()).thenReturn(listOps);
        service = new OfflineQueueService(redisTemplate, objectMapper);
    }

    @Test
    void enqueuePushesTrimsTo100AndSetsSevenDayTtl() {
        ClipPushMessage msg = sampleMessage("https://example.com");

        service.enqueue("dev-laptop", msg);

        verify(listOps).rightPush(eq("offline:queue:dev-laptop"), anyString());
        verify(listOps).trim("offline:queue:dev-laptop", -100, -1);
        verify(redisTemplate).expire("offline:queue:dev-laptop", Duration.ofDays(7));
    }

    @Test
    void drainPopsInFifoOrderAndSkipsMalformedJson() throws Exception {
        ClipPushMessage first = sampleMessage("first");
        ClipPushMessage second = sampleMessage("second");
        String firstJson = objectMapper.writeValueAsString(first);
        String secondJson = objectMapper.writeValueAsString(second);

        when(listOps.leftPop("offline:queue:dev-laptop"))
                .thenReturn(firstJson, "{invalid-json", secondJson, null);

        List<ClipPushMessage> drained = service.drain("dev-laptop");

        assertEquals(2, drained.size());
        assertEquals("first", drained.get(0).rawContent());
        assertEquals("second", drained.get(1).rawContent());
    }

    private ClipPushMessage sampleMessage(String content) {
        return new ClipPushMessage(
                UUID.randomUUID(),
                10L,
                "dev-phone",
                "Phone",
                null,
                ClipContentType.TEXT,
                content,
                "hash",
                "UNOPENED",
                Map.of(),
                Instant.now()
        );
    }
}
