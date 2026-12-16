package com.clipbridge.sync.device;

import com.clipbridge.sync.auth.User;
import com.clipbridge.sync.auth.UserRepository;
import com.clipbridge.sync.common.ConflictException;
import com.clipbridge.sync.common.ForbiddenException;
import com.clipbridge.sync.common.ResourceNotFoundException;
import com.clipbridge.sync.common.TooManyRequestsException;
import com.clipbridge.sync.common.UnauthorizedException;
import com.clipbridge.sync.device.dto.DevicePreferencesRequest;
import com.clipbridge.sync.device.dto.DeviceResponse;
import com.clipbridge.sync.device.dto.DeviceTokenResponse;
import com.clipbridge.sync.device.dto.PairDeviceRequest;
import com.clipbridge.sync.device.dto.PairingCodeResponse;
import com.clipbridge.sync.device.dto.RegisterCurrentDeviceRequest;
import com.clipbridge.sync.security.DeviceRevocationStore;
import com.clipbridge.sync.security.JwtService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Coordinates 6-digit Redis pairing codes, device registration, preferences, and revocation.
 */
@Service
@RequiredArgsConstructor
public class DevicePairingService {

    static final String PAIR_KEY_PREFIX = "pair:";
    static final String FAIL_KEY_PREFIX = "pair:fail:";
    static final Duration PAIR_TTL = Duration.ofSeconds(300);
    static final Duration FAIL_WINDOW = Duration.ofSeconds(60);
    static final Duration REVOCATION_TTL = Duration.ofDays(30);
    static final int MAX_FAIL_ATTEMPTS = 5;
    private static final int MAX_CODE_GENERATION_ATTEMPTS = 5;

    private final SecureRandom secureRandom = new SecureRandom();
    private final RegisteredDeviceRepository deviceRepository;
    private final UserRepository userRepository;
    private final StringRedisTemplate redisTemplate;
    private final JwtService jwtService;
    private final DeviceRevocationStore revocationStore;

    public PairingCodeResponse generatePairingCode(Long userId) {
        String userIdValue = String.valueOf(userId);
        for (int attempt = 0; attempt < MAX_CODE_GENERATION_ATTEMPTS; attempt++) {
            String code = String.format("%06d", secureRandom.nextInt(1_000_000));
            Boolean created = redisTemplate.opsForValue()
                    .setIfAbsent(PAIR_KEY_PREFIX + code, userIdValue, PAIR_TTL);
            if (Boolean.TRUE.equals(created)) {
                return new PairingCodeResponse(code, PAIR_TTL.toSeconds());
            }
        }
        throw new IllegalStateException("Unable to allocate a unique 6-digit pairing code");
    }

    @Transactional
    public DeviceTokenResponse pairWithCode(PairDeviceRequest request, String clientIp) {
        String failKey = FAIL_KEY_PREFIX + clientIp;
        if (isRateLimited(failKey)) {
            throw new TooManyRequestsException("Too many failed pairing attempts. Please try again in 60 seconds.");
        }

        String rawUserId = redisTemplate.opsForValue().getAndDelete(PAIR_KEY_PREFIX + request.pairingCode());
        if (rawUserId == null || rawUserId.isBlank()) {
            recordFailedAttempt(failKey);
            throw new IllegalArgumentException("Invalid or expired pairing code");
        }

        Long userId = Long.parseLong(rawUserId);
        return upsertAndIssueToken(userId, request.deviceUuid(), request.deviceName(), request.deviceType());
    }

    @Transactional
    public DeviceTokenResponse registerCurrentDevice(Long userId, RegisterCurrentDeviceRequest request) {
        return upsertAndIssueToken(userId, request.deviceUuid(), request.deviceName(), request.deviceType());
    }

    @Transactional(readOnly = true)
    public List<DeviceResponse> listDevices(Long userId) {
        return deviceRepository.findAllByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(device -> DeviceResponse.from(device, revocationStore.isOnline(device.getDeviceUuid())))
                .toList();
    }

    @Transactional
    public DeviceResponse updatePreferences(Long userId, String deviceUuid, DevicePreferencesRequest request) {
        RegisteredDevice device = findOwnedDevice(userId, deviceUuid);
        device.setAutoCopyEnabled(request.autoCopyEnabled());
        device.setAutoOpenUrls(request.autoOpenUrls());
        RegisteredDevice saved = deviceRepository.save(device);
        return DeviceResponse.from(saved, revocationStore.isOnline(saved.getDeviceUuid()));
    }

    @Transactional
    public void revokeDevice(Long userId, String deviceUuid) {
        RegisteredDevice device = findOwnedDevice(userId, deviceUuid);
        deviceRepository.delete(device);
        revocationStore.markRevoked(device.getDeviceUuid(), REVOCATION_TTL);
    }

    private DeviceTokenResponse upsertAndIssueToken(
            Long userId,
            String rawDeviceUuid,
            String rawDeviceName,
            DeviceType deviceType
    ) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("User account no longer exists"));

        String deviceUuid = rawDeviceUuid.trim();
        String deviceName = rawDeviceName.trim();

        RegisteredDevice device = deviceRepository.findByDeviceUuid(deviceUuid)
                .map(existing -> {
                    if (!existing.getUserId().equals(userId)) {
                        throw new ConflictException("Device UUID is already registered to another account");
                    }
                    existing.setDeviceName(deviceName);
                    existing.setDeviceType(deviceType);
                    existing.setLastSeenAt(Instant.now());
                    return existing;
                })
                .orElseGet(() -> RegisteredDevice.builder()
                        .deviceUuid(deviceUuid)
                        .userId(userId)
                        .deviceName(deviceName)
                        .deviceType(deviceType)
                        .autoCopyEnabled(true)
                        .autoOpenUrls(false)
                        .build());

        RegisteredDevice saved = deviceRepository.save(device);
        // Clear any prior revocation entry when the same owner explicitly re-pairs this device UUID.
        revocationStore.clearRevoked(saved.getDeviceUuid());

        String deviceToken = jwtService.generateDeviceToken(
                user.getId(),
                user.getEmail(),
                saved.getDeviceUuid(),
                saved.getDeviceType().name()
        );
        return new DeviceTokenResponse(
                deviceToken,
                saved.getDeviceUuid(),
                user.getId(),
                saved.getDeviceName(),
                saved.getDeviceType()
        );
    }

    private RegisteredDevice findOwnedDevice(Long userId, String deviceUuid) {
        RegisteredDevice device = deviceRepository.findByDeviceUuid(deviceUuid)
                .orElseThrow(() -> new ResourceNotFoundException("Device not found"));
        if (!device.getUserId().equals(userId)) {
            throw new ForbiddenException("Device does not belong to the authenticated user");
        }
        return device;
    }

    private boolean isRateLimited(String failKey) {
        String countRaw = redisTemplate.opsForValue().get(failKey);
        if (countRaw == null) {
            return false;
        }
        try {
            return Long.parseLong(countRaw) >= MAX_FAIL_ATTEMPTS;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    private void recordFailedAttempt(String failKey) {
        Long count = redisTemplate.opsForValue().increment(failKey);
        if (count != null && count == 1L) {
            redisTemplate.expire(failKey, FAIL_WINDOW);
        }
    }
}
