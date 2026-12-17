package com.clipbridge.sync.device;

import com.clipbridge.sync.auth.User;
import com.clipbridge.sync.auth.UserRepository;
import com.clipbridge.sync.common.ConflictException;
import com.clipbridge.sync.common.ForbiddenException;
import com.clipbridge.sync.common.TooManyRequestsException;
import com.clipbridge.sync.device.dto.DevicePreferencesRequest;
import com.clipbridge.sync.device.dto.DeviceResponse;
import com.clipbridge.sync.device.dto.DeviceTokenResponse;
import com.clipbridge.sync.device.dto.PairDeviceRequest;
import com.clipbridge.sync.device.dto.PairingCodeResponse;
import com.clipbridge.sync.security.DeviceRevocationStore;
import com.clipbridge.sync.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DevicePairingServiceTest {

    @Mock
    private RegisteredDeviceRepository deviceRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOps;

    @Mock
    private JwtService jwtService;

    @Mock
    private DeviceRevocationStore revocationStore;

    @InjectMocks
    private DevicePairingService service;

    @BeforeEach
    void setUp() {
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOps);
    }

    @Test
    void generatePairingCodeStoresSixDigitsWith300sTtl() {
        when(valueOps.setIfAbsent(any(String.class), eq("10"), eq(Duration.ofSeconds(300)))).thenReturn(true);

        PairingCodeResponse response = service.generatePairingCode(10L);

        assertTrue(response.pairingCode().matches("^\\d{6}$"));
        assertEquals(300L, response.expiresInSeconds());
    }

    @Test
    void pairWithCodeConsumesCodeAndIssuesDeviceToken() {
        when(valueOps.get("pair:fail:127.0.0.1")).thenReturn(null);
        when(valueOps.getAndDelete("pair:482915")).thenReturn("10");
        User user = User.builder().id(10L).email("alice@example.com").fullName("Alice").passwordHash("h").build();
        when(userRepository.findById(10L)).thenReturn(Optional.of(user));
        when(deviceRepository.findByDeviceUuid("dev-1")).thenReturn(Optional.empty());
        when(deviceRepository.save(any(RegisteredDevice.class))).thenAnswer(inv -> inv.getArgument(0));
        when(jwtService.generateDeviceToken(10L, "alice@example.com", "dev-1", "DESKTOP_AGENT"))
                .thenReturn("dev-jwt");

        DeviceTokenResponse response = service.pairWithCode(
                new PairDeviceRequest("482915", "Windows Laptop", DeviceType.DESKTOP_AGENT, "dev-1"),
                "127.0.0.1"
        );

        assertEquals("dev-jwt", response.deviceToken());
        assertEquals("dev-1", response.deviceUuid());
        verify(revocationStore).clearRevoked("dev-1");
    }

    @Test
    void pairRejectsWhenRateLimited() {
        when(valueOps.get("pair:fail:10.0.0.5")).thenReturn("5");

        assertThrows(TooManyRequestsException.class, () -> service.pairWithCode(
                new PairDeviceRequest("123456", "Phone", DeviceType.WEB_PWA, "dev-2"),
                "10.0.0.5"
        ));
    }

    @Test
    void pairRecordsFailureAndSetsWindowOnFirstInvalidAttempt() {
        when(valueOps.get("pair:fail:10.0.0.5")).thenReturn(null);
        when(valueOps.getAndDelete("pair:000000")).thenReturn(null);
        when(valueOps.increment("pair:fail:10.0.0.5")).thenReturn(1L);

        assertThrows(IllegalArgumentException.class, () -> service.pairWithCode(
                new PairDeviceRequest("000000", "Phone", DeviceType.WEB_PWA, "dev-2"),
                "10.0.0.5"
        ));

        verify(redisTemplate).expire("pair:fail:10.0.0.5", Duration.ofSeconds(60));
    }

    @Test
    void pairRejectsCrossUserDeviceHijack() {
        when(valueOps.get("pair:fail:127.0.0.1")).thenReturn(null);
        when(valueOps.getAndDelete("pair:111222")).thenReturn("20");
        User user20 = User.builder().id(20L).email("bob@example.com").fullName("Bob").passwordHash("h").build();
        when(userRepository.findById(20L)).thenReturn(Optional.of(user20));
        RegisteredDevice ownedBy10 = RegisteredDevice.builder()
                .deviceUuid("dev-shared")
                .userId(10L)
                .deviceName("Alice Laptop")
                .deviceType(DeviceType.DESKTOP_AGENT)
                .build();
        when(deviceRepository.findByDeviceUuid("dev-shared")).thenReturn(Optional.of(ownedBy10));

        assertThrows(ConflictException.class, () -> service.pairWithCode(
                new PairDeviceRequest("111222", "Hijack", DeviceType.WEB_PWA, "dev-shared"),
                "127.0.0.1"
        ));
    }

    @Test
    void revokeAndPreferencesEnforceOwnership() {
        RegisteredDevice ownedBy10 = RegisteredDevice.builder()
                .deviceUuid("dev-1")
                .userId(10L)
                .deviceName("Laptop")
                .deviceType(DeviceType.DESKTOP_AGENT)
                .build();
        when(deviceRepository.findByDeviceUuid("dev-1")).thenReturn(Optional.of(ownedBy10));

        assertThrows(ForbiddenException.class,
                () -> service.updatePreferences(99L, "dev-1", new DevicePreferencesRequest(false, true)));

        when(deviceRepository.save(any(RegisteredDevice.class))).thenAnswer(inv -> inv.getArgument(0));
        when(revocationStore.isOnline("dev-1")).thenReturn(true);
        DeviceResponse updated = service.updatePreferences(10L, "dev-1", new DevicePreferencesRequest(false, true));
        assertEquals(false, updated.autoCopyEnabled());
        assertEquals(true, updated.autoOpenUrls());

        service.revokeDevice(10L, "dev-1");
        verify(deviceRepository).delete(ownedBy10);
        verify(revocationStore).markRevoked("dev-1", Duration.ofDays(30));
    }
}
