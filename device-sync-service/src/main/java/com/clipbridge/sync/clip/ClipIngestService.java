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
import com.clipbridge.sync.kafka.KafkaTopicConfig;
import com.clipbridge.sync.security.ClipBridgePrincipal;
import com.clipbridge.sync.security.DeviceRevocationStore;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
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

/**
 * Coordinates clip validation, 5s SHA-256 deduplication, STOMP/offline fan-out, and Kafka publishing.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ClipIngestService {

    public static final int MAX_TEXT_BYTES = 100 * 1024;
    public static final int MAX_IMAGE_BYTES = 2 * 1024 * 1024;
    static final String DEDUP_KEY_PREFIX = "dedup:";
    static final Duration DEDUP_TTL = Duration.ofSeconds(5);
    private static final Set<String> ALLOWED_MIME_TYPES = Set.of("image/png", "image/jpeg", "image/webp");
    private static final String USER_CLIPS_DEST = "/queue/clips";
    private static final String WEB_SESSION_DEVICE = "web-session";

    private final RegisteredDeviceRepository deviceRepository;
    private final StringRedisTemplate redisTemplate;
    private final DeviceRevocationStore revocationStore;
    private final OfflineQueueService offlineQueueService;
    private final SimpMessagingTemplate messagingTemplate;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final VaultMediaClient vaultMediaClient;
    private final ObjectMapper objectMapper;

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
        dispatchAndPublish(
                clipUuid,
                principal.userId(),
                sourceDeviceUuid,
                targetDeviceUuid,
                contentType,
                content,
                contentHash,
                Map.of()
        );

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

        dispatchAndPublish(
                clipUuid,
                principal.userId(),
                sourceDeviceUuid,
                targetDeviceUuid,
                ClipContentType.IMAGE,
                displayName,
                contentHash,
                metadata
        );

        return new ClipUploadResponse(clipUuid, false, stored.imageUrl());
    }

    private void dispatchAndPublish(
            UUID clipUuid,
            Long userId,
            String sourceDeviceUuid,
            String targetDeviceUuid,
            ClipContentType contentType,
            String rawContent,
            String contentHash,
            Map<String, Object> metadata
    ) {
        Instant now = Instant.now();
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
                now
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

        ClipCreatedEvent event = new ClipCreatedEvent(
                clipUuid,
                userId,
                sourceDeviceUuid,
                targetDeviceUuid,
                contentType,
                rawContent,
                contentHash,
                metadata,
                now
        );
        publishToKafka(userId, event);
    }

    private void publishToKafka(Long userId, ClipCreatedEvent event) {
        try {
            String json = objectMapper.writeValueAsString(event);
            CompletableFuture<SendResult<String, String>> future = kafkaTemplate.send(
                    KafkaTopicConfig.CLIP_EVENTS_TOPIC,
                    String.valueOf(userId),
                    json
            );
            if (future != null) {
                future.whenComplete((result, ex) -> {
                    if (ex != null) {
                        log.error(
                                "Failed to publish clipUuid={} to Kafka topic={}",
                                event.clipUuid(),
                                KafkaTopicConfig.CLIP_EVENTS_TOPIC,
                                ex
                        );
                    } else {
                        log.debug(
                                "Published clipUuid={} to Kafka topic={}",
                                event.clipUuid(),
                                KafkaTopicConfig.CLIP_EVENTS_TOPIC
                        );
                    }
                });
            }
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize ClipCreatedEvent", ex);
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
