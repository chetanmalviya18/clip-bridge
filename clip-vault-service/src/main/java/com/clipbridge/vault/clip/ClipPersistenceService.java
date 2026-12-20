package com.clipbridge.vault.clip;

import com.clipbridge.vault.clip.dto.ClipCreatedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

/**
 * Persists internal ClipCreatedEvent records idempotently into clip_items.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ClipPersistenceService {

    private final ClipItemRepository clipItemRepository;
    private final ClipClassifier clipClassifier;

    /**
     * Inserts a new clip if clipUuid does not already exist; returns empty when skipped as duplicate/pre-persisted.
     */
    @Transactional
    public Optional<ClipItem> persistIfAbsent(ClipCreatedEvent event) {
        if (event == null || event.clipUuid() == null || event.userId() == null
                || event.sourceDeviceUuid() == null || event.rawContent() == null) {
            throw new IllegalArgumentException("ClipCreatedEvent missing required fields");
        }

        if (clipItemRepository.existsByClipUuid(event.clipUuid())) {
            log.debug("Skipping already persisted clipUuid={}", event.clipUuid());
            return Optional.empty();
        }

        ClipClassifier.ClassifiedClip classified = clipClassifier.classify(
                event.contentType(),
                event.rawContent(),
                event.metadata()
        );

        ClipItem item = ClipItem.builder()
                .clipUuid(event.clipUuid())
                .userId(event.userId())
                .sourceDeviceUuid(event.sourceDeviceUuid())
                .targetDeviceUuid(event.targetDeviceUuid())
                .contentType(classified.contentType())
                .rawContent(event.rawContent())
                .contentHash(event.contentHash() != null ? event.contentHash() : "")
                .status(ClipStatus.UNOPENED)
                .pinned(false)
                .overdue(false)
                .metadata(classified.metadata())
                .createdAt(event.createdAt() != null ? event.createdAt() : Instant.now())
                .build();

        ClipItem saved = clipItemRepository.save(item);
        log.debug("Persisted clipUuid={} userId={} type={}", saved.getClipUuid(), saved.getUserId(), saved.getContentType());
        return Optional.of(saved);
    }
}
