package com.clipbridge.vault.clip;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data JPA repository for durable clip items.
 */
public interface ClipItemRepository extends JpaRepository<ClipItem, Long> {

    Optional<ClipItem> findByClipUuid(UUID clipUuid);

    boolean existsByClipUuid(UUID clipUuid);

    List<ClipItem> findByUserId(Long userId);

    @Query("""
            SELECT c FROM ClipItem c
            WHERE c.contentType = com.clipbridge.vault.clip.ClipContentType.URL
              AND c.status = com.clipbridge.vault.clip.ClipStatus.UNOPENED
              AND c.overdue = false
              AND c.createdAt <= :cutoff
            """)
    List<ClipItem> findOverdueCandidates(@Param("cutoff") Instant cutoff);
}
