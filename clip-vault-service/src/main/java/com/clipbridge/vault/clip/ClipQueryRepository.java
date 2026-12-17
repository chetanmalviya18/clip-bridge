package com.clipbridge.vault.clip;

import com.clipbridge.vault.clip.dto.ClipSearchFilter;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * Abstracts user-scoped clip filtering and hybrid keyword search across Postgres and test H2.
 */
public interface ClipQueryRepository {

    Page<ClipItem> search(ClipSearchFilter filter, Pageable pageable);
}
