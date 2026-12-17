package com.clipbridge.vault.clip;

import com.clipbridge.vault.clip.dto.ClipSearchFilter;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Production PostgreSQL hybrid search combining GIN tsvector ranking and escaped ILIKE matching.
 */
@Repository
@Profile("!test")
@RequiredArgsConstructor
public class PostgresClipQueryRepository implements ClipQueryRepository {

    private static final String SELECT_COLUMNS = """
            id, clip_uuid, user_id, source_device_uuid, target_device_uuid,
            content_type, raw_content, content_hash, status, is_pinned,
            is_overdue, metadata, created_at, opened_at
            """;

    private final EntityManager entityManager;

    @Override
    @SuppressWarnings("unchecked")
    public Page<ClipItem> search(ClipSearchFilter filter, Pageable pageable) {
        Map<String, Object> params = new HashMap<>();
        String whereClause = buildWhereClause(filter, params);

        String dataSql = "SELECT " + SELECT_COLUMNS
                + " FROM clip_items "
                + whereClause
                + " ORDER BY is_pinned DESC, created_at DESC";
        String countSql = "SELECT COUNT(*) FROM clip_items " + whereClause;

        Query dataQuery = entityManager.createNativeQuery(dataSql, ClipItem.class);
        Query countQuery = entityManager.createNativeQuery(countSql);

        params.forEach((key, value) -> {
            dataQuery.setParameter(key, value);
            countQuery.setParameter(key, value);
        });

        dataQuery.setFirstResult((int) pageable.getOffset());
        dataQuery.setMaxResults(pageable.getPageSize());

        List<ClipItem> content = dataQuery.getResultList();
        long total = ((Number) countQuery.getSingleResult()).longValue();
        return new PageImpl<>(content, pageable, total);
    }

    static String buildWhereClause(ClipSearchFilter filter, Map<String, Object> params) {
        StringBuilder where = new StringBuilder("WHERE user_id = :userId");
        params.put("userId", filter.userId());

        if (filter.status() != null) {
            where.append(" AND status = :status");
            params.put("status", filter.status().name());
        }
        if (filter.type() != null) {
            where.append(" AND content_type = :contentType");
            params.put("contentType", filter.type().name());
        }
        if (filter.isOverdue() != null) {
            where.append(" AND is_overdue = :isOverdue");
            params.put("isOverdue", filter.isOverdue());
        }
        if (filter.isPinned() != null) {
            where.append(" AND is_pinned = :isPinned");
            params.put("isPinned", filter.isPinned());
        }
        if (filter.query() != null && !filter.query().isBlank()) {
            String trimmed = filter.query().trim();
            where.append("""
                     AND (
                        search_vector @@ plainto_tsquery('english', :q)
                        OR raw_content ILIKE :likePattern ESCAPE '\\'
                        OR COALESCE(metadata->>'title', '') ILIKE :likePattern ESCAPE '\\'
                        OR COALESCE(metadata->>'domain', '') ILIKE :likePattern ESCAPE '\\'
                    )
                    """);
            params.put("q", trimmed);
            params.put("likePattern", wrapLikePattern(trimmed));
        }

        return where.toString();
    }

    static String wrapLikePattern(String rawQuery) {
        String escaped = rawQuery
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }
}
