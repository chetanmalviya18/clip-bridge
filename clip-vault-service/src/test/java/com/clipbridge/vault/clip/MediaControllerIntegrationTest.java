package com.clipbridge.vault.clip;

import com.clipbridge.vault.security.InternalSecretFilter;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class MediaControllerIntegrationTest {

    private static final byte[] VALID_PNG = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x42};

    @Autowired
    private MockMvc mockMvc;

    @Value("${clipbridge.jwt.secret}")
    private String jwtSecret;

    @Value("${clipbridge.internal.secret}")
    private String internalSecret;

    @MockitoBean
    private StringRedisTemplate redisTemplate;

    @Test
    void internalEndpointRequiresValidSecretAndRejectsUserJwt() throws Exception {
        UUID clipUuid = UUID.randomUUID();
        MockMultipartFile file = new MockMultipartFile("file", "snap.png", "image/png", VALID_PNG);
        String userJwt = mintUserToken(10L, "owner@example.com");

        // Missing internal secret -> 401
        mockMvc.perform(multipart("/internal/clips/media")
                        .file(file)
                        .param("clipUuid", clipUuid.toString())
                        .param("userId", "10")
                        .param("sourceDeviceUuid", "dev-1")
                        .param("contentHash", "abc123"))
                .andExpect(status().isUnauthorized());

        // User JWT cannot access /internal/** -> 401
        mockMvc.perform(multipart("/internal/clips/media")
                        .file(file)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userJwt)
                        .param("clipUuid", clipUuid.toString())
                        .param("userId", "10")
                        .param("sourceDeviceUuid", "dev-1")
                        .param("contentHash", "abc123"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void storesViaInternalSecretAndEnforcesUserOwnershipOnImageDownload() throws Exception {
        UUID clipUuid = UUID.randomUUID();
        MockMultipartFile file = new MockMultipartFile("file", "snap.png", "image/png", VALID_PNG);

        mockMvc.perform(multipart("/internal/clips/media")
                        .file(file)
                        .header(InternalSecretFilter.HEADER_INTERNAL_SECRET, internalSecret)
                        .param("clipUuid", clipUuid.toString())
                        .param("userId", "10")
                        .param("sourceDeviceUuid", "dev-1")
                        .param("contentHash", "abc123"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.imageUrl").value("/api/v1/clips/" + clipUuid + "/image"));

        String ownerToken = mintUserToken(10L, "owner@example.com");
        String otherToken = mintUserToken(99L, "other@example.com");
        when(redisTemplate.hasKey("revoked:device:dev-1")).thenReturn(false);

        mockMvc.perform(get("/api/v1/clips/{clipUuid}/image", clipUuid)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(content().bytes(VALID_PNG));

        mockMvc.perform(get("/api/v1/clips/{clipUuid}/image", clipUuid)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/clips/{clipUuid}/image", UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isNotFound());
    }

    private String mintUserToken(Long userId, String email) {
        SecretKey key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(email)
                .claim("userId", userId)
                .claim("deviceUuid", "dev-1")
                .claim("deviceType", "WEB_PWA")
                .claim("tokenType", "DEVICE")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(3600)))
                .signWith(key)
                .compact();
    }
}
