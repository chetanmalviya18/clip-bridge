package com.clipbridge.vault.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;

/**
 * Validates stateless HMAC-SHA256 JWTs issued by device-sync-service.
 */
@Service
public class JwtService {

    private static final String CLAIM_USER_ID = "userId";
    private static final String CLAIM_DEVICE_UUID = "deviceUuid";
    private static final String CLAIM_DEVICE_TYPE = "deviceType";
    private static final String CLAIM_TOKEN_TYPE = "tokenType";

    private final SecretKey signingKey;

    public JwtService(JwtProperties properties) {
        byte[] keyBytes = properties.getSecret() != null
                ? properties.getSecret().getBytes(StandardCharsets.UTF_8)
                : new byte[0];
        if (keyBytes.length < 32) {
            throw new IllegalStateException("clipbridge.jwt.secret must be at least 32 bytes long");
        }
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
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
