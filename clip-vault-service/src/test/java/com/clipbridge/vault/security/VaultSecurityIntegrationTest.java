package com.clipbridge.vault.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Map;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(VaultSecurityIntegrationTest.ProbeControllerConfig.class)
class VaultSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Value("${clipbridge.jwt.secret}")
    private String jwtSecret;

    @MockitoBean
    private StringRedisTemplate redisTemplate;

    @TestConfiguration
    static class ProbeControllerConfig {

        @RestController
        static class SecurityProbeController {
            @GetMapping("/api/v1/clips/security-probe")
            Map<String, Object> probe(@AuthenticationPrincipal ClipBridgePrincipal principal) {
                return Map.of(
                        "userId", principal.userId(),
                        "email", principal.email(),
                        "deviceUuid", principal.deviceUuid() == null ? "" : principal.deviceUuid()
                );
            }
        }
    }

    @Test
    void allowsValidNonRevokedDeviceTokenAndRejectsRevokedDeviceWith401() throws Exception {
        String activeToken = mintDeviceToken(7L, "alice@example.com", "dev-active");
        String revokedToken = mintDeviceToken(7L, "alice@example.com", "dev-revoked");

        when(redisTemplate.hasKey("revoked:device:dev-active")).thenReturn(false);
        when(redisTemplate.hasKey("revoked:device:dev-revoked")).thenReturn(true);

        mockMvc.perform(get("/api/v1/clips/security-probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + activeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(7))
                .andExpect(jsonPath("$.deviceUuid").value("dev-active"));

        mockMvc.perform(get("/api/v1/clips/security-probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + revokedToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void rejectsMissingOrTamperedJwtWith401Json() throws Exception {
        mockMvc.perform(get("/api/v1/clips/security-probe"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(get("/api/v1/clips/security-probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid.jwt.value"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    private String mintDeviceToken(Long userId, String email, String deviceUuid) {
        SecretKey key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(email)
                .claim("userId", userId)
                .claim("deviceUuid", deviceUuid)
                .claim("deviceType", "DESKTOP_AGENT")
                .claim("tokenType", "DEVICE")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(3600)))
                .signWith(key)
                .compact();
    }
}
