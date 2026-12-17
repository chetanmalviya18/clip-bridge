package com.clipbridge.vault.clip;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/**
 * Spring Data JPA repository for <= 2 MB screenshot attachments.
 */
public interface ClipAttachmentRepository extends JpaRepository<ClipAttachment, UUID> {
}
