package com.clipbridge.sync.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

/**
 * Issues and validates stateless HMAC-SHA256 JWTs for users and paired devices.
 */
@Service
public class JwtService {

    public static final String TOKEN_TYPE_USER = "USER";
    public static final String TOKEN_TYPE_DEVICE = "DEVICE";

    private static final String CLAIM_USER_ID = "userId";
    private static final String CLAIM_DEVICE_UUID = "deviceUuid";
    private static final String CLAIM_DEVICE_TYPE = "deviceType";
    private static final String CLAIM_TOKEN_TYPE = "tokenType";

    private final JwtProperties properties;
    private final SecretKey signingKey;

    public JwtService(JwtProperties properties) {
        this.properties = properties;
        byte[] keyBytes = properties.getSecret() != null
                ? properties.getSecret().getBytes(StandardCharsets.UTF_8)
                : new byte[0];
        if (keyBytes.length < 32) {
            throw new IllegalStateException("clipbridge.jwt.secret must be at least 32 bytes long");
        }
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
    }

    public String generateUserToken(Long userId, String email) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(email)
                .claim(CLAIM_USER_ID, userId)
                .claim(CLAIM_TOKEN_TYPE, TOKEN_TYPE_USER)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusMillis(properties.getUserTokenExpirationMs())))
                .signWith(signingKey)
                .compact();
    }

    public String generateDeviceToken(Long userId, String email, String deviceUuid, String deviceType) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(email)
                .claim(CLAIM_USER_ID, userId)
                .claim(CLAIM_DEVICE_UUID, deviceUuid)
                .claim(CLAIM_DEVICE_TYPE, deviceType)
                .claim(CLAIM_TOKEN_TYPE, TOKEN_TYPE_DEVICE)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusMillis(properties.getDeviceTokenExpirationMs())))
                .signWith(signingKey)
                .compact();
    }

    public ClipBridgePrincipal parseAndValidate(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();

        Number rawUserId = claims.get(CLAIM_USER_ID, Number.class);
        if (rawUserId == null || claims.getSubject() == null) {
            throw new IllegalArgumentException("JWT missing required subject or userId claim");
        }

        return new ClipBridgePrincipal(
                rawUserId.longValue(),
                claims.getSubject(),
                claims.get(CLAIM_DEVICE_UUID, String.class),
                claims.get(CLAIM_DEVICE_TYPE, String.class),
                claims.get(CLAIM_TOKEN_TYPE, String.class)
        );
    }
}
