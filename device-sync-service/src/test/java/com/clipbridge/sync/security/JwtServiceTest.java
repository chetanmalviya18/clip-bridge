package com.clipbridge.sync.security;

import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtServiceTest {

    private static final String TEST_SECRET = "test-only-clipbridge-jwt-secret-at-least-32-bytes";

    @Test
    void generatesAndValidatesUserToken() {
        JwtProperties props = new JwtProperties();
        props.setSecret(TEST_SECRET);
        JwtService jwtService = new JwtService(props);

        String token = jwtService.generateUserToken(42L, "alice@example.com");
        ClipBridgePrincipal principal = jwtService.parseAndValidate(token);

        assertEquals(42L, principal.userId());
        assertEquals("alice@example.com", principal.email());
        assertEquals(JwtService.TOKEN_TYPE_USER, principal.tokenType());
        assertNull(principal.deviceUuid());
    }

    @Test
    void generatesAndValidatesDeviceToken() {
        JwtProperties props = new JwtProperties();
        props.setSecret(TEST_SECRET);
        JwtService jwtService = new JwtService(props);

        String token = jwtService.generateDeviceToken(7L, "bob@example.com", "dev-win-01", "DESKTOP_AGENT");
        ClipBridgePrincipal principal = jwtService.parseAndValidate(token);

        assertEquals(7L, principal.userId());
        assertEquals("bob@example.com", principal.email());
        assertEquals("dev-win-01", principal.deviceUuid());
        assertEquals("DESKTOP_AGENT", principal.deviceType());
        assertEquals(JwtService.TOKEN_TYPE_DEVICE, principal.tokenType());
    }

    @Test
    void rejectsExpiredOrTamperedTokens() {
        JwtProperties props = new JwtProperties();
        props.setSecret(TEST_SECRET);
        props.setUserTokenExpirationMs(-1000L);
        JwtService expiredService = new JwtService(props);

        String expired = expiredService.generateUserToken(1L, "user@example.com");
        assertThrows(JwtException.class, () -> expiredService.parseAndValidate(expired));
        assertThrows(JwtException.class, () -> expiredService.parseAndValidate("invalid.jwt.token"));
    }

    @Test
    void rejectsShortSecretsAtStartup() {
        JwtProperties props = new JwtProperties();
        props.setSecret("too-short");
        assertThrows(IllegalStateException.class, () -> new JwtService(props));
    }
}
