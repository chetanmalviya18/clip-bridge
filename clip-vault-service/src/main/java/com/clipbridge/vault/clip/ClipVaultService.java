package com.clipbridge.vault.clip;

import com.clipbridge.vault.clip.dto.ClipResponse;
import com.clipbridge.vault.clip.dto.ClipSearchFilter;
import com.clipbridge.vault.clip.dto.ClipUpdateEvent;
import com.clipbridge.vault.clip.dto.PageResponse;
import com.clipbridge.vault.common.ForbiddenException;
import com.clipbridge.vault.common.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Manages user-scoped clip queries, lifecycle transitions, pinning, and cascading deletion.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ClipVaultService {

    private static final int MAX_PAGE_SIZE = 50;

    private final ClipItemRepository clipItemRepository;
    private final ClipAttachmentRepository attachmentRepository;
    private final ClipQueryRepository clipQueryRepository;
    private final RedisClipUpdatePublisher updatePublisher;

    @Transactional(readOnly = true)
    public PageResponse<ClipResponse> listClips(
            Long userId,
            ClipStatus status,
            ClipContentType type,
            Boolean isOverdue,
            Boolean isPinned,
            String query,
            int page,
            int size
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), MAX_PAGE_SIZE);

        ClipSearchFilter filter = new ClipSearchFilter(userId, status, type, isOverdue, isPinned, query);
        Page<ClipResponse> results = clipQueryRepository
                .search(filter, PageRequest.of(safePage, safeSize))
                .map(ClipResponse::fromItem);

        return PageResponse.fromPage(results);
    }

    @Transactional
    public ClipResponse updateStatus(UUID clipUuid, Long userId, ClipStatus targetStatus) {
        ClipItem item = findOwnedClip(clipUuid, userId);

        item.setStatus(targetStatus);
        if (targetStatus == ClipStatus.OPENED && item.getOpenedAt() == null) {
            item.setOpenedAt(Instant.now());
        }
        if (targetStatus != ClipStatus.UNOPENED) {
            item.setOverdue(false);
        }

        ClipItem saved = clipItemRepository.save(item);
        updatePublisher.publish(ClipUpdateEvent.fromItem("STATUS_UPDATED", saved));
        log.debug("Updated status clipUuid={} userId={} status={}", clipUuid, userId, targetStatus);
        return ClipResponse.fromItem(saved);
    }

    @Transactional
    public ClipResponse updatePin(UUID clipUuid, Long userId, boolean pinned) {
        ClipItem item = findOwnedClip(clipUuid, userId);
        item.setPinned(pinned);

        ClipItem saved = clipItemRepository.save(item);
        updatePublisher.publish(ClipUpdateEvent.fromItem("PIN_UPDATED", saved));
        log.debug("Updated pin clipUuid={} userId={} pinned={}", clipUuid, userId, pinned);
        return ClipResponse.fromItem(saved);
    }

    @Transactional
    public void deleteClip(UUID clipUuid, Long userId) {
        ClipItem item = findOwnedClip(clipUuid, userId);
        if (attachmentRepository.existsById(clipUuid)) {
            attachmentRepository.deleteById(clipUuid);
        }
        clipItemRepository.delete(item);
        updatePublisher.publish(ClipUpdateEvent.deleted(clipUuid, userId));
        log.debug("Deleted clipUuid={} userId={}", clipUuid, userId);
    }

    private ClipItem findOwnedClip(UUID clipUuid, Long userId) {
        ClipItem item = clipItemRepository.findByClipUuid(clipUuid)
                .orElseThrow(() -> new ResourceNotFoundException("Clip not found: " + clipUuid));
        if (!item.getUserId().equals(userId)) {
            throw new ForbiddenException("You do not have access to this clip");
        }
        return item;
    }
}
