package com.clipbridge.vault.clip;

import com.clipbridge.vault.clip.dto.InternalMediaResponse;
import com.clipbridge.vault.common.ForbiddenException;
import com.clipbridge.vault.common.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Validates, stores, and enforces ownership on <= 2 MB screenshot attachments in PostgreSQL BYTEA.
 */
@Service
@RequiredArgsConstructor
public class MediaStorageService {

    public static final int MAX_IMAGE_BYTES = 2 * 1024 * 1024;
    private static final Set<String> ALLOWED_MIME_TYPES = Set.of("image/png", "image/jpeg", "image/webp");

    private final ClipItemRepository clipItemRepository;
    private final ClipAttachmentRepository attachmentRepository;

    @Transactional
    public InternalMediaResponse saveMedia(
            UUID clipUuid,
            Long userId,
            String sourceDeviceUuid,
            String targetDeviceUuid,
            String contentHash,
            MultipartFile file
    ) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Screenshot file must not be empty");
        }
        if (file.getSize() > MAX_IMAGE_BYTES) {
            throw new IllegalArgumentException("Screenshot exceeds maximum allowed size of 2 MB");
        }

        String mimeType = file.getContentType();
        if (mimeType == null || !ALLOWED_MIME_TYPES.contains(mimeType.toLowerCase())) {
            throw new IllegalArgumentException("Only PNG, JPEG, and WebP images are supported");
        }
        String normalizedMime = mimeType.toLowerCase();

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw new IllegalArgumentException("Unable to read uploaded image bytes", ex);
        }

        if (bytes.length == 0 || bytes.length > MAX_IMAGE_BYTES) {
            throw new IllegalArgumentException("Screenshot size must be between 1 byte and 2 MB");
        }
        if (!matchesImageSignature(normalizedMime, bytes)) {
            throw new IllegalArgumentException("File content does not match declared image MIME type");
        }

        String imageUrl = "/api/v1/clips/" + clipUuid + "/image";
        if (clipItemRepository.existsByClipUuid(clipUuid)) {
            return new InternalMediaResponse(clipUuid, imageUrl, normalizedMime, bytes.length);
        }

        String safeFileName = sanitizeFileName(file.getOriginalFilename(), normalizedMime);
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("imageUrl", imageUrl);
        metadata.put("mimeType", normalizedMime);
        metadata.put("sizeBytes", bytes.length);

        ClipItem clipItem = ClipItem.builder()
                .clipUuid(clipUuid)
                .userId(userId)
                .sourceDeviceUuid(sourceDeviceUuid)
                .targetDeviceUuid(targetDeviceUuid != null && !targetDeviceUuid.isBlank() ? targetDeviceUuid.trim() : null)
                .contentType(ClipContentType.IMAGE)
                .rawContent(safeFileName)
                .contentHash(contentHash)
                .status(ClipStatus.UNOPENED)
                .metadata(metadata)
                .build();
        clipItemRepository.saveAndFlush(clipItem);

        ClipAttachment attachment = ClipAttachment.builder()
                .clipUuid(clipUuid)
                .userId(userId)
                .mimeType(normalizedMime)
                .sizeBytes(bytes.length)
                .data(bytes)
                .build();
        attachmentRepository.save(attachment);

        return new InternalMediaResponse(clipUuid, imageUrl, normalizedMime, bytes.length);
    }

    @Transactional(readOnly = true)
    public ClipAttachment getMediaForUser(UUID clipUuid, Long userId) {
        ClipAttachment attachment = attachmentRepository.findById(clipUuid)
                .orElseThrow(() -> new ResourceNotFoundException("Clip image not found"));
        if (!attachment.getUserId().equals(userId)) {
            throw new ForbiddenException("You do not have permission to access this clip image");
        }
        return attachment;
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

    private String sanitizeFileName(String originalFilename, String mimeType) {
        if (originalFilename != null && !originalFilename.isBlank()) {
            String base = originalFilename.replace('\\', '/');
            int slash = base.lastIndexOf('/');
            String name = slash >= 0 ? base.substring(slash + 1) : base;
            if (!name.isBlank()) {
                return name.length() > 120 ? name.substring(0, 120) : name;
            }
        }
        return switch (mimeType) {
            case "image/jpeg" -> "screenshot.jpg";
            case "image/webp" -> "screenshot.webp";
            default -> "screenshot.png";
        };
    }
}
