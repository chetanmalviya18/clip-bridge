package com.clipbridge.sync.ws;

import com.clipbridge.sync.security.DeviceRevocationStore;
import com.clipbridge.sync.security.JwtProperties;
import com.clipbridge.sync.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StompAuthChannelInterceptorTest {

    @Mock
    private DeviceRevocationStore revocationStore;

    @Mock
    private MessageChannel channel;

    private JwtService jwtService;
    private StompAuthChannelInterceptor interceptor;

    @BeforeEach
    void setUp() {
        JwtProperties props = new JwtProperties();
        props.setSecret("test-only-clipbridge-jwt-secret-at-least-32-bytes");
        jwtService = new JwtService(props);
        interceptor = new StompAuthChannelInterceptor(jwtService, revocationStore);
    }

    @Test
    void authenticatesValidDeviceConnectFrame() {
        String token = jwtService.generateDeviceToken(42L, "user@example.com", "dev-win-1", "DESKTOP_AGENT");
        when(revocationStore.isRevoked("dev-win-1")).thenReturn(false);

        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.setNativeHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        accessor.setLeaveMutable(true);
        Message<byte[]> msg = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        Message<?> result = interceptor.preSend(msg, channel);
        StompHeaderAccessor out = StompHeaderAccessor.wrap(result);
        StompDevicePrincipal principal = assertInstanceOf(StompDevicePrincipal.class, out.getUser());
        assertEquals("dev-win-1", principal.getName());
        assertEquals(42L, principal.userId());
    }

    @Test
    void rejectsMissingHeaderUserOnlyTokenAndRevokedDevice() {
        StompHeaderAccessor missing = StompHeaderAccessor.create(StompCommand.CONNECT);
        Message<byte[]> missingMsg = MessageBuilder.createMessage(new byte[0], missing.getMessageHeaders());
        assertThrows(IllegalArgumentException.class, () -> interceptor.preSend(missingMsg, channel));

        String userToken = jwtService.generateUserToken(42L, "user@example.com");
        StompHeaderAccessor userAcc = StompHeaderAccessor.create(StompCommand.CONNECT);
        userAcc.setNativeHeader(HttpHeaders.AUTHORIZATION, "Bearer " + userToken);
        Message<byte[]> userMsg = MessageBuilder.createMessage(new byte[0], userAcc.getMessageHeaders());
        assertThrows(IllegalArgumentException.class, () -> interceptor.preSend(userMsg, channel));

        String revokedToken = jwtService.generateDeviceToken(42L, "user@example.com", "dev-bad", "WEB_PWA");
        when(revocationStore.isRevoked("dev-bad")).thenReturn(true);
        StompHeaderAccessor revAcc = StompHeaderAccessor.create(StompCommand.CONNECT);
        revAcc.setNativeHeader(HttpHeaders.AUTHORIZATION, "Bearer " + revokedToken);
        Message<byte[]> revMsg = MessageBuilder.createMessage(new byte[0], revAcc.getMessageHeaders());
        assertThrows(IllegalArgumentException.class, () -> interceptor.preSend(revMsg, channel));
    }
}
