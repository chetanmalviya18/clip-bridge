package com.clipbridge.sync.clip;

import com.clipbridge.sync.auth.dto.RegisterRequest;
import com.clipbridge.sync.clip.dto.InternalMediaResponse;
import com.clipbridge.sync.clip.dto.PushClipRequest;
import com.clipbridge.sync.device.DeviceType;
import com.clipbridge.sync.device.dto.RegisterCurrentDeviceRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ClipControllerIntegrationTest {

    private static final byte[] VALID_PNG = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x01};

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private StringRedisTemplate redisTemplate;

    @MockitoBean
    private KafkaTemplate<String, String> kafkaTemplate;

    @MockitoBean
    private VaultMediaClient vaultMediaClient;

    private final Map<String, String> redisStore = new ConcurrentHashMap<>();

    @BeforeEach
    void setUpRedisMock() {
        redisStore.clear();
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valueOps = Mockito.mock(ValueOperations.class);
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOps);
        lenient().when(redisTemplate.hasKey(anyString())).thenAnswer(inv -> redisStore.containsKey(inv.getArgument(0)));
        lenient().when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            String val = inv.getArgument(1);
            return redisStore.putIfAbsent(key, val) == null;
        });
    }

    @Test
    void pushAndUploadFlowWithDeduplicationAndValidation() throws Exception {
        String deviceToken = registerAndPairDevice();

        // 1. First push succeeds (202, deduplicated=false)
        mockMvc.perform(post("/api/v1/clips/push")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + deviceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new PushClipRequest("https://github.com/spring-projects", null, null))))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.clipUuid").isNotEmpty())
                .andExpect(jsonPath("$.deduplicated").value(false));

        // 2. Immediate duplicate push is suppressed (deduplicated=true)
        mockMvc.perform(post("/api/v1/clips/push")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + deviceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new PushClipRequest("https://github.com/spring-projects", null, null))))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.deduplicated").value(true));

        // 3. Oversized >100 KB text returns 413
        String oversized = "x".repeat(ClipIngestService.MAX_TEXT_BYTES + 1);
        mockMvc.perform(post("/api/v1/clips/push")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + deviceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new PushClipRequest(oversized, null, null))))
                .andExpect(status().isPayloadTooLarge());

        // 4. Valid PNG upload returns 202 with imageUrl
        when(vaultMediaClient.uploadMedia(any(UUID.class), anyLong(), anyString(), any(), anyString(), any()))
                .thenAnswer(inv -> new InternalMediaResponse(
                        inv.getArgument(0),
                        "/api/v1/clips/" + inv.getArgument(0) + "/image",
                        "image/png",
                        VALID_PNG.length
                ));
        MockMultipartFile png = new MockMultipartFile("file", "clip.png", "image/png", VALID_PNG);

        mockMvc.perform(multipart("/api/v1/clips/upload")
                        .file(png)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + deviceToken))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.deduplicated").value(false))
                .andExpect(jsonPath("$.imageUrl").isNotEmpty());

        // 5. Spoofed non-PNG returns 400
        MockMultipartFile spoofed = new MockMultipartFile("file", "bad.png", "image/png", "not-png".getBytes());
        mockMvc.perform(multipart("/api/v1/clips/upload")
                        .file(spoofed)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + deviceToken))
                .andExpect(status().isBadRequest());
    }

    private String registerAndPairDevice() throws Exception {
        MvcResult reg = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("clips@example.com", "Password123", "Clip User"))))
                .andExpect(status().isCreated())
                .andReturn();
        String userToken = objectMapper.readTree(reg.getResponse().getContentAsString()).get("accessToken").asText();

        MvcResult dev = mockMvc.perform(post("/api/v1/devices/register-current")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterCurrentDeviceRequest("Browser", DeviceType.WEB_PWA, "web-clip-1"))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(dev.getResponse().getContentAsString()).get("deviceToken").asText();
    }
}
