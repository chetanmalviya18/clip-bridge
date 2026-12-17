package com.clipbridge.vault.clip;

import com.clipbridge.vault.clip.dto.ClipSearchFilter;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PostgresClipQueryRepositoryTest {

    @Test
    void escapesWildcardsAndBackslashesInLikePattern() {
        assertEquals("%100\\%\\_match\\\\path%", PostgresClipQueryRepository.wrapLikePattern("100%_match\\path"));
    }

    @Test
    void buildsHybridTsvectorAndIlikeWhereClauseWithAllFilters() {
        Map<String, Object> params = new HashMap<>();
        ClipSearchFilter filter = new ClipSearchFilter(
                42L,
                ClipStatus.UNOPENED,
                ClipContentType.URL,
                true,
                false,
                "jav_100%"
        );

        String where = PostgresClipQueryRepository.buildWhereClause(filter, params);

        assertTrue(where.contains("user_id = :userId"));
        assertTrue(where.contains("status = :status"));
        assertTrue(where.contains("content_type = :contentType"));
        assertTrue(where.contains("is_overdue = :isOverdue"));
        assertTrue(where.contains("is_pinned = :isPinned"));
        assertTrue(where.contains("search_vector @@ plainto_tsquery('english', :q)"));
        assertTrue(where.contains("raw_content ILIKE :likePattern ESCAPE '\\'"));
        assertTrue(where.contains("COALESCE(metadata->>'title', '') ILIKE :likePattern ESCAPE '\\'"));
        assertEquals(42L, params.get("userId"));
        assertEquals("UNOPENED", params.get("status"));
        assertEquals("URL", params.get("contentType"));
        assertEquals("%jav\\_100\\%%", params.get("likePattern"));
    }
}
