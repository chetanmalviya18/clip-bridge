package com.clipbridge.vault.watchdog;

import com.clipbridge.vault.clip.ClipItem;
import com.clipbridge.vault.clip.ClipItemRepository;
import com.clipbridge.vault.clip.RedisClipUpdatePublisher;
import com.clipbridge.vault.clip.dto.ClipUpdateEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Hourly scheduler that marks UNOPENED URLs older than 24 hours as overdue and alerts clients once.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ForgottenLinkWatchdog {

    private static final Duration OVERDUE_AGE = Duration.ofHours(24);

    private final ClipItemRepository clipItemRepository;
    private final RedisClipUpdatePublisher updatePublisher;

    @Scheduled(fixedDelayString = "${clipbridge.watchdog.interval-ms:3600000}")
    @Transactional
    public void runWatchdog() {
        flagOverdueLinks();
    }

    @Transactional
    public int flagOverdueLinks() {
        Instant cutoff = Instant.now().minus(OVERDUE_AGE);
        List<ClipItem> candidates = clipItemRepository.findOverdueCandidates(cutoff);
        if (candidates.isEmpty()) {
            return 0;
        }

        candidates.forEach(item -> item.setOverdue(true));
        List<ClipItem> updated = clipItemRepository.saveAll(candidates);
        updated.forEach(item -> updatePublisher.publish(ClipUpdateEvent.fromItem("OVERDUE", item)));

        log.info("Flagged {} UNOPENED URL clips as overdue (>24h)", updated.size());
        return updated.size();
    }
}
