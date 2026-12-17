package com.clipbridge.vault.clip;

import com.clipbridge.vault.clip.dto.ClipSearchFilter;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * H2-compatible test query implementation mirroring PostgresClipQueryRepository semantics.
 */
@Repository
@Profile("test")
@RequiredArgsConstructor
public class H2TestClipQueryRepository implements ClipQueryRepository {

    private final ClipItemRepository clipItemRepository;

    @Override
    public Page<ClipItem> search(ClipSearchFilter filter, Pageable pageable) {
        String normalizedQuery = filter.query() != null && !filter.query().isBlank()
                ? filter.query().trim().toLowerCase(Locale.ROOT)
                : null;

        List<ClipItem> filtered = clipItemRepository.findByUserId(filter.userId()).stream()
                .filter(item -> filter.status() == null || item.getStatus() == filter.status())
                .filter(item -> filter.type() == null || item.getContentType() == filter.type())
                .filter(item -> filter.isOverdue() == null || item.isOverdue() == filter.isOverdue())
                .filter(item -> filter.isPinned() == null || item.isPinned() == filter.isPinned())
                .filter(item -> normalizedQuery == null || matchesKeyword(item, normalizedQuery))
                .sorted(Comparator
                        .comparing(ClipItem::isPinned).reversed()
                        .thenComparing(ClipItem::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        int start = (int) Math.min(pageable.getOffset(), filtered.size());
        int end = Math.min(start + pageable.getPageSize(), filtered.size());
        return new PageImpl<>(filtered.subList(start, end), pageable, filtered.size());
    }

    private boolean matchesKeyword(ClipItem item, String queryLower) {
        if (containsIgnoreCase(item.getRawContent(), queryLower)) {
            return true;
        }
        Map<String, Object> metadata = item.getMetadata();
        if (metadata == null) {
            return false;
        }
        return containsIgnoreCase(asString(metadata.get("title")), queryLower)
                || containsIgnoreCase(asString(metadata.get("domain")), queryLower);
    }

    private boolean containsIgnoreCase(String field, String queryLower) {
        return field != null && field.toLowerCase(Locale.ROOT).contains(queryLower);
    }

    private String asString(Object value) {
        return value == null ? null : value.toString();
    }
}
