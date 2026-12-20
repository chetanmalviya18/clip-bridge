package com.clipbridge.sync.device;

import com.clipbridge.sync.auth.dto.RegisterRequest;
import com.clipbridge.sync.device.dto.DevicePreferencesRequest;
import com.clipbridge.sync.device.dto.PairDeviceRequest;
import com.clipbridge.sync.device.dto.RegisterCurrentDeviceRequest;
import com.fasterxml.jackson.databind.JsonNode;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class DeviceControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private StringRedisTemplate redisTemplate;

    private final Map<String, String> redisStore = new ConcurrentHashMap<>();

    @BeforeEach
    void setUpRedisMock() {
        redisStore.clear();
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valueOps = Mockito.mock(ValueOperations.class);
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOps);
        lenient().when(redisTemplate.hasKey(anyString())).thenAnswer(inv -> redisStore.containsKey(inv.getArgument(0)));
        lenient().when(redisTemplate.delete(anyString())).thenAnswer(inv -> redisStore.remove(inv.getArgument(0)) != null);
        lenient().when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            String val = inv.getArgument(1);
            return redisStore.putIfAbsent(key, val) == null;
        });
        lenient().doAnswer(inv -> {
            redisStore.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(valueOps).set(anyString(), anyString(), any(Duration.class));
        lenient().when(valueOps.get(anyString())).thenAnswer(inv -> redisStore.get(inv.getArgument(0)));
        lenient().when(valueOps.getAndDelete(anyString())).thenAnswer(inv -> redisStore.remove(inv.getArgument(0)));
        lenient().when(valueOps.increment(anyString())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            long next = Long.parseLong(redisStore.getOrDefault(key, "0")) + 1L;
            redisStore.put(key, String.valueOf(next));
            return next;
        });
    }

    @Test
    void fullPairingLifecyclePreferencesAndRevocationFlow() throws Exception {
        // 1. Register user
        MvcResult reg = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("pair@example.com", "Password123", "Pair User"))))
                .andExpect(status().isCreated())
                .andReturn();
        String userToken = objectMapper.readTree(reg.getResponse().getContentAsString()).get("accessToken").asText();

        // 2. Register current browser device
        mockMvc.perform(post("/api/v1/devices/register-current")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterCurrentDeviceRequest("Chrome Laptop", DeviceType.WEB_PWA, "web-dev-1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deviceToken").isNotEmpty())
                .andExpect(jsonPath("$.deviceUuid").value("web-dev-1"));

        // 3. Generate 6-digit pairing code
        MvcResult codeRes = mockMvc.perform(post("/api/v1/devices/pairing-code")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiresInSeconds").value(300))
                .andReturn();
        String code = objectMapper.readTree(codeRes.getResponse().getContentAsString()).get("pairingCode").asText();

        // 4. Pair desktop agent with code
        MvcResult pairRes = mockMvc.perform(post("/api/v1/devices/pair")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new PairDeviceRequest(code, "Windows Agent", DeviceType.DESKTOP_AGENT, "agent-1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deviceToken").isNotEmpty())
                .andReturn();
        String agentToken = objectMapper.readTree(pairRes.getResponse().getContentAsString()).get("deviceToken").asText();

        // 5. Reusing consumed code fails with 400
        mockMvc.perform(post("/api/v1/devices/pair")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new PairDeviceRequest(code, "Retry", DeviceType.DESKTOP_AGENT, "agent-2"))))
                .andExpect(status().isBadRequest());

        // 6. List devices & update preferences using agentToken
        mockMvc.perform(get("/api/v1/devices")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(patch("/api/v1/devices/agent-1/preferences")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new DevicePreferencesRequest(false, true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.autoCopyEnabled").value(false))
                .andExpect(jsonPath("$.autoOpenUrls").value(true));

        // 7. Revoke agent-1 using userToken -> agentToken immediately gets 401
        mockMvc.perform(delete("/api/v1/devices/agent-1")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/devices")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rateLimitsAfterFiveInvalidPairingAttempts() throws Exception {
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/v1/devices/pair")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new PairDeviceRequest("999999", "Bad", DeviceType.WEB_PWA, "bad-" + i))))
                    .andExpect(status().isBadRequest());
        }

        JsonNode sixth = objectMapper.readTree(mockMvc.perform(post("/api/v1/devices/pair")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new PairDeviceRequest("999999", "Bad", DeviceType.WEB_PWA, "bad-6"))))
                .andExpect(status().isTooManyRequests())
                .andReturn().getResponse().getContentAsString());

        org.junit.jupiter.api.Assertions.assertEquals(429, sixth.get("status").asInt());
    }

    @Test
    void ignoresSpoofedForwardedForFromUntrustedIpAndUsesProxyHeaderFromDockerSubnet() throws Exception {
        // Direct client (public IP) spoofing X-Forwarded-For on every call must still hit 429
        for (int i = 0; i < 5; i++) {
            int idx = i;
            mockMvc.perform(post("/api/v1/devices/pair")
                            .with(req -> {
                                req.setRemoteAddr("198.51.100.77");
                                return req;
                            })
                            .header("X-Forwarded-For", "203.0.113." + (10 + idx))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new PairDeviceRequest("999999", "Spoof", DeviceType.WEB_PWA, "spoof-" + idx))))
                    .andExpect(status().isBadRequest());
        }

        mockMvc.perform(post("/api/v1/devices/pair")
                        .with(req -> {
                            req.setRemoteAddr("198.51.100.77");
                            return req;
                        })
                        .header("X-Forwarded-For", "203.0.113.99")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new PairDeviceRequest("999999", "Spoof", DeviceType.WEB_PWA, "spoof-6"))))
                .andExpect(status().isTooManyRequests());

        // Trusted reverse-proxy subnet (e.g. Caddy on Docker bridge 172.18.0.2) respects Caddy's X-Forwarded-For
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/v1/devices/pair")
                            .with(req -> {
                                req.setRemoteAddr("172.18.0.2");
                                return req;
                            })
                            .header("X-Forwarded-For", "203.0.113.50")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new PairDeviceRequest("999999", "Proxied", DeviceType.WEB_PWA, "proxy-" + i))))
                    .andExpect(status().isBadRequest());
        }

        mockMvc.perform(post("/api/v1/devices/pair")
                        .with(req -> {
                            req.setRemoteAddr("172.18.0.2");
                            return req;
                        })
                        .header("X-Forwarded-For", "203.0.113.50")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new PairDeviceRequest("999999", "Proxied", DeviceType.WEB_PWA, "proxy-6"))))
                .andExpect(status().isTooManyRequests());
    }
}
