package com.clipbridge.sync.ws;

import com.clipbridge.sync.security.ClipBridgePrincipal;
import com.clipbridge.sync.security.DeviceRevocationStore;
import com.clipbridge.sync.security.JwtService;
import io.jsonwebtoken.JwtException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;

/**
 * Authenticates STOMP CONNECT frames using Bearer JWTs and checks Redis device revocation.
 */
@Component
@RequiredArgsConstructor
public class StompAuthChannelInterceptor implements ChannelInterceptor {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final DeviceRevocationStore revocationStore;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || !StompCommand.CONNECT.equals(accessor.getCommand())) {
            return message;
        }

        String authHeader = accessor.getFirstNativeHeader(HttpHeaders.AUTHORIZATION);
        if (authHeader == null) {
            authHeader = accessor.getFirstNativeHeader("authorization");
        }
        if (authHeader == null || !authHeader.startsWith(BEARER_PREFIX)) {
            throw new IllegalArgumentException("Missing Bearer Authorization header on STOMP CONNECT");
        }

        String token = authHeader.substring(BEARER_PREFIX.length()).trim();
        ClipBridgePrincipal principal;
        try {
            principal = jwtService.parseAndValidate(token);
        } catch (JwtException | IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid or expired JWT on STOMP CONNECT", ex);
        }

        if (principal.deviceUuid() == null || principal.deviceUuid().isBlank()) {
            throw new IllegalArgumentException("Device-scoped JWT required for STOMP connection");
        }
        if (revocationStore.isRevoked(principal.deviceUuid())) {
            throw new IllegalArgumentException("Device token has been revoked");
        }

        accessor.setUser(new StompDevicePrincipal(principal));
        return message;
    }
}
