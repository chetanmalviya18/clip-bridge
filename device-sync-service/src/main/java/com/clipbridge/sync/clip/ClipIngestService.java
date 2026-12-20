package com.clipbridge.sync.clip;

import com.clipbridge.sync.clip.dto.ClipContentType;
import com.clipbridge.sync.clip.dto.ClipCreatedEvent;
import com.clipbridge.sync.clip.dto.ClipPushMessage;
import com.clipbridge.sync.clip.dto.ClipPushResponse;
import com.clipbridge.sync.clip.dto.ClipUploadResponse;
import com.clipbridge.sync.clip.dto.InternalMediaResponse;
import com.clipbridge.sync.clip.dto.PushClipRequest;
import com.clipbridge.sync.common.ForbiddenException;
import com.clipbridge.sync.common.PayloadTooLargeException;
import com.clipbridge.sync.common.ResourceNotFoundException;
import com.clipbridge.sync.device.RegisteredDevice;
import com.clipbridge.sync.device.RegisteredDeviceRepository;
import com.clipbridge.sync.security.ClipBridgePrincipal;
import com.clipbridge.sync.security.DeviceRevocationStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Coordinates clip validation, 5s SHA-256 deduplication, STOMP/offline fan-out, and async vault event delivery.
 */
@Service
@Slf4j
public class ClipIngestService {

    public static final int MAX_TEXT_BYTES = 100 * 1024;
    public static final int MAX_IMAGE_BYTES = 2 * 1024 * 1024;
    static final String DEDUP_KEY_PREFIX = "dedup:";
    static final Duration DEDUP_TTL = Duration.ofSeconds(5);
    static final int MAX_EVENT_RETRIES = 2;
    static final Duration DEFAULT_EVENT_RETRY_DELAY = Duration.ofSeconds(1);
    private static final Set<String> ALLOWED_MIME_TYPES = Set.of("image/png", "image/jpeg", "image/webp");
    private static final String USER_CLIPS_DEST = "/queue/clips";
    private static final String WEB_SESSION_DEVICE = "web-session";

    private final RegisteredDeviceRepository deviceRepository;
    private final StringRedisTemplate redisTemplate;
    private final DeviceRevocationStore revocationStore;
    private final OfflineQueueService offlineQueueService;
    private final SimpMessagingTemplate messagingTemplate;
    private final VaultMediaClient vaultMediaClient;
    private final VaultEventClient vaultEventClient;
    private final Executor eventExecutor;
    private final Duration eventRetryDelay;

    @Autowired
    public ClipIngestService(
            RegisteredDeviceRepository deviceRepository,
            StringRedisTemplate redisTemplate,
            DeviceRevocationStore revocationStore,
            OfflineQueueService offlineQueueService,
            SimpMessagingTemplate messagingTemplate,
            VaultMediaClient vaultMediaClient,
            VaultEventClient vaultEventClient
    ) {
        this(
                deviceRepository,
                redisTemplate,
                revocationStore,
                offlineQueueService,
                messagingTemplate,
                vaultMediaClient,
                vaultEventClient,
                Executors.newVirtualThreadPerTaskExecutor(),
                DEFAULT_EVENT_RETRY_DELAY
        );
    }

    ClipIngestService(
            RegisteredDeviceRepository deviceRepository,
            StringRedisTemplate redisTemplate,
            DeviceRevocationStore revocationStore,
            OfflineQueueService offlineQueueService,
            SimpMessagingTemplate messagingTemplate,
            VaultMediaClient vaultMediaClient,
            VaultEventClient vaultEventClient,
            Executor eventExecutor,
            Duration eventRetryDelay
    ) {
        this.deviceRepository = deviceRepository;
        this.redisTemplate = redisTemplate;
        this.revocationStore = revocationStore;
        this.offlineQueueService = offlineQueueService;
        this.messagingTemplate = messagingTemplate;
        this.vaultMediaClient = vaultMediaClient;
        this.vaultEventClient = vaultEventClient;
        this.eventExecutor = eventExecutor;
        this.eventRetryDelay = eventRetryDelay;
    }

    public ClipPushResponse pushClip(ClipBridgePrincipal principal, PushClipRequest request) {
        String content = request.content();
        byte[] contentBytes = content.getBytes(StandardCharsets.UTF_8);
        if (contentBytes.length > MAX_TEXT_BYTES) {
            throw new PayloadTooLargeException("Text clip exceeds maximum allowed size of 100 KB");
        }

        String sourceDeviceUuid = resolveSourceDeviceUuid(principal);
        String targetDeviceUuid = normalizeTargetDeviceUuid(principal.userId(), request.targetDeviceUuid());

        String contentHash = sha256Hex(contentBytes);
        if (!acquireDedupLock(principal.userId(), contentHash)) {
            return new ClipPushResponse(null, true);
        }

        ClipContentType contentType = resolveTextType(request.contentType(), content);
        UUID clipUuid = UUID.randomUUID();
        Instant now = Instant.now();
        dispatchToDevices(
                clipUuid,
                principal.userId(),
                sourceDeviceUuid,
                targetDeviceUuid,
                contentType,
                content,
                contentHash,
                Map.of(),
                now
        );

        ClipCreatedEvent event = new ClipCreatedEvent(
                clipUuid,
                principal.userId(),
                sourceDeviceUuid,
                targetDeviceUuid,
                contentType,
                content,
                contentHash,
                Map.of(),
                now
        );
        publishEventAsync(event);

        return new ClipPushResponse(clipUuid, false);
    }

    public ClipUploadResponse uploadScreenshot(
            ClipBridgePrincipal principal,
            MultipartFile file,
            String rawTargetDeviceUuid
    ) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Screenshot file must not be empty");
        }
        if (file.getSize() > MAX_IMAGE_BYTES) {
            throw new PayloadTooLargeException("Screenshot exceeds maximum allowed size of 2 MB");
        }

        String rawMime = file.getContentType();
        if (rawMime == null || !ALLOWED_MIME_TYPES.contains(rawMime.toLowerCase())) {
            throw new IllegalArgumentException("Only PNG, JPEG, and WebP screenshots are supported");
        }
        String mimeType = rawMime.toLowerCase();

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw new IllegalArgumentException("Unable to read uploaded screenshot", ex);
        }
        if (bytes.length > MAX_IMAGE_BYTES) {
            throw new PayloadTooLargeException("Screenshot exceeds maximum allowed size of 2 MB");
        }
        if (!matchesImageSignature(mimeType, bytes)) {
            throw new IllegalArgumentException("File content does not match declared image MIME type");
        }

        String sourceDeviceUuid = resolveSourceDeviceUuid(principal);
        String targetDeviceUuid = normalizeTargetDeviceUuid(principal.userId(), rawTargetDeviceUuid);

        String contentHash = sha256Hex(bytes);
        if (!acquireDedupLock(principal.userId(), contentHash)) {
            return new ClipUploadResponse(null, true, null);
        }

        UUID clipUuid = UUID.randomUUID();
        InternalMediaResponse stored = vaultMediaClient.uploadMedia(
                clipUuid,
                principal.userId(),
                sourceDeviceUuid,
                targetDeviceUuid,
                contentHash,
                file
        );

        String displayName = file.getOriginalFilename() != null && !file.getOriginalFilename().isBlank()
                ? file.getOriginalFilename()
                : "screenshot";

        Map<String, Object> metadata = Map.of(
                "imageUrl", stored.imageUrl(),
                "mimeType", stored.mimeType(),
                "sizeBytes", stored.sizeBytes()
        );

        dispatchToDevices(
                clipUuid,
                principal.userId(),
                sourceDeviceUuid,
                targetDeviceUuid,
                ClipContentType.IMAGE,
                displayName,
                contentHash,
                metadata,
                Instant.now()
        );

        return new ClipUploadResponse(clipUuid, false, stored.imageUrl());
    }

    private void dispatchToDevices(
            UUID clipUuid,
            Long userId,
            String sourceDeviceUuid,
            String targetDeviceUuid,
            ClipContentType contentType,
            String rawContent,
            String contentHash,
            Map<String, Object> metadata,
            Instant timestamp
    ) {
        List<RegisteredDevice> userDevices = deviceRepository.findAllByUserIdOrderByCreatedAtDesc(userId);
        String sourceDeviceName = userDevices.stream()
                .filter(d -> d.getDeviceUuid().equals(sourceDeviceUuid))
                .map(RegisteredDevice::getDeviceName)
                .findFirst()
                .orElse("Web Session");

        ClipPushMessage pushMessage = new ClipPushMessage(
                clipUuid,
                userId,
                sourceDeviceUuid,
                sourceDeviceName,
                targetDeviceUuid,
                contentType,
                rawContent,
                contentHash,
                "UNOPENED",
                metadata,
                timestamp
        );

        for (RegisteredDevice device : userDevices) {
            String candidateUuid = device.getDeviceUuid();
            boolean shouldDeliver = targetDeviceUuid != null
                    ? candidateUuid.equals(targetDeviceUuid)
                    : !candidateUuid.equals(sourceDeviceUuid);

            if (!shouldDeliver) {
                continue;
            }

            if (revocationStore.isOnline(candidateUuid)) {
                messagingTemplate.convertAndSendToUser(candidateUuid, USER_CLIPS_DEST, pushMessage);
            } else {
                offlineQueueService.enqueue(candidateUuid, pushMessage);
            }
        }
    }

    CompletableFuture<Void> publishEventAsync(ClipCreatedEvent event) {
        return CompletableFuture.runAsync(() -> postEventWithRetries(event), eventExecutor);
    }

    private void postEventWithRetries(ClipCreatedEvent event) {
        for (int attempt = 0; attempt <= MAX_EVENT_RETRIES; attempt++) {
            try {
                vaultEventClient.postEvent(event);
                log.debug(
                        "Delivered clipUuid={} to endpoint={}",
                        event.clipUuid(),
                        VaultEventClient.INTERNAL_EVENTS_PATH
                );
                return;
            } catch (Exception ex) {
                if (attempt < MAX_EVENT_RETRIES) {
                    if (!pauseBeforeRetry()) {
                        log.error(
                                "Interrupted retrying clipUuid={} for endpoint={}",
                                event.clipUuid(),
                                VaultEventClient.INTERNAL_EVENTS_PATH
                        );
                        return;
                    }
                } else {
                    log.error(
                            "Failed to deliver clipUuid={} to endpoint={} after {} attempts",
                            event.clipUuid(),
                            VaultEventClient.INTERNAL_EVENTS_PATH,
                            MAX_EVENT_RETRIES + 1,
                            ex
                    );
                }
            }
        }
    }

    private boolean pauseBeforeRetry() {
        if (eventRetryDelay == null || eventRetryDelay.isZero() || eventRetryDelay.isNegative()) {
            return true;
        }
        try {
            Thread.sleep(eventRetryDelay);
            return true;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private String resolveSourceDeviceUuid(ClipBridgePrincipal principal) {
        return principal.deviceUuid() != null && !principal.deviceUuid().isBlank()
                ? principal.deviceUuid()
                : WEB_SESSION_DEVICE;
    }

    private String normalizeTargetDeviceUuid(Long userId, String rawTargetDeviceUuid) {
        if (rawTargetDeviceUuid == null || rawTargetDeviceUuid.isBlank()) {
            return null;
        }
        String trimmed = rawTargetDeviceUuid.trim();
        RegisteredDevice target = deviceRepository.findByDeviceUuid(trimmed)
                .orElseThrow(() -> new ResourceNotFoundException("Target device not found"));
        if (!target.getUserId().equals(userId)) {
            throw new ForbiddenException("Target device does not belong to the authenticated user");
        }
        return trimmed;
    }

    private boolean acquireDedupLock(Long userId, String sha256) {
        String key = DEDUP_KEY_PREFIX + userId + ":" + sha256;
        return Boolean.TRUE.equals(redisTemplate.opsForValue().setIfAbsent(key, "1", DEDUP_TTL));
    }

    private ClipContentType resolveTextType(ClipContentType requested, String content) {
        if (requested != null && requested != ClipContentType.IMAGE) {
            return requested;
        }
        String trimmed = content.trim();
        if (isHttpUrl(trimmed)) {
            return ClipContentType.URL;
        }
        if (looksLikeCommand(trimmed)) {
            return ClipContentType.COMMAND;
        }
        if (looksLikeCode(trimmed)) {
            return ClipContentType.CODE;
        }
        return ClipContentType.TEXT;
    }

    private boolean isHttpUrl(String value) {
        if (value.contains(" ") || value.contains("\n")) {
            return false;
        }
        if (!(value.startsWith("http://") || value.startsWith("https://"))) {
            return false;
        }
        try {
            URI uri = URI.create(value);
            return uri.getHost() != null && !uri.getHost().isBlank();
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private boolean looksLikeCommand(String value) {
        if (value.contains("\n")) {
            return false;
        }
        String lower = value.toLowerCase();
        return lower.startsWith("docker ") || lower.startsWith("git ")
                || lower.startsWith("mvn ") || lower.startsWith("npm ")
                || lower.startsWith("kubectl ") || lower.startsWith("curl ")
                || lower.startsWith("ssh ") || lower.startsWith("sudo ");
    }

    private boolean looksLikeCode(String value) {
        return value.contains("\n") && (value.contains("{") || value.contains(";")
                || value.contains("def ") || value.contains("function ")
                || value.contains("SELECT "));
    }

    private boolean matchesImageSignature(String mimeType, byte[] bytes) {
        return switch (mimeType) {
            case "image/png" -> bytes.length >= 8
                    && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 0x50
                    && bytes[2] == 0x4E && bytes[3] == 0x47
                    && bytes[4] == 0x0D && bytes[5] == 0x0A
                    && bytes[6] == 0x1A && bytes[7] == 0x0A;
            case "image/jpeg" -> bytes.length >= 3
                    && (bytes[0] & 0xFF) == 0xFF
                    && (bytes[1] & 0xFF) == 0xD8
                    && (bytes[2] & 0xFF) == 0xFF;
            case "image/webp" -> bytes.length >= 12
                    && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                    && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P';
            default -> false;
        };
    }

    private String sha256Hex(byte[] data) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(data);
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }
}
