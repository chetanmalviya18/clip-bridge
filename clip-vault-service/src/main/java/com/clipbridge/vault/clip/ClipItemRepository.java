package com.clipbridge.vault.clip;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data JPA repository for durable clip items.
 */
public interface ClipItemRepository extends JpaRepository<ClipItem, Long> {

    Optional<ClipItem> findByClipUuid(UUID clipUuid);

    boolean existsByClipUuid(UUID clipUuid);
}
