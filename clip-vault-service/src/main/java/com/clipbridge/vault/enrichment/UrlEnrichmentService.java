package com.clipbridge.vault.enrichment;

import com.clipbridge.vault.clip.ClipContentType;
import com.clipbridge.vault.clip.ClipItem;
import com.clipbridge.vault.clip.ClipItemRepository;
import com.clipbridge.vault.clip.RedisClipUpdatePublisher;
import com.clipbridge.vault.clip.dto.ClipUpdateEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Connection;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Asynchronously scrapes OpenGraph metadata and favicon for URL clips on Java 21 Virtual Threads.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class UrlEnrichmentService {

    private static final int MAX_DESCRIPTION_LENGTH = 300;
    private static final int MAX_TITLE_LENGTH = 200;

    private final ClipItemRepository clipItemRepository;
    private final SsrfValidator ssrfValidator;
    private final DocumentFetcher documentFetcher;
    private final RedisClipUpdatePublisher updatePublisher;

    @Async
    public void enrichAsync(UUID clipUuid) {
        if (clipUuid == null) {
            return;
        }
        try {
            ClipItem item = clipItemRepository.findByClipUuid(clipUuid).orElse(null);
            if (item == null || item.getContentType() != ClipContentType.URL) {
                return;
            }
            enrichItem(item);
        } catch (Exception ex) {
            log.warn("URL enrichment skipped/failed for clipUuid={}: {}", clipUuid, ex.getMessage());
        }
    }

    void enrichItem(ClipItem item) throws IOException {
        URI targetUri = ssrfValidator.validate(item.getRawContent());
        Connection.Response response = documentFetcher.fetch(targetUri);

        if (isRedirectStatus(response.statusCode())) {
            String location = response.header("Location");
            if (location == null || location.isBlank()) {
                return;
            }
            URI redirectUri = targetUri.resolve(location.trim());
            targetUri = ssrfValidator.validate(redirectUri);
            response = documentFetcher.fetch(targetUri);
        }

        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            return;
        }

        Document document = response.parse();
        Map<String, Object> mergedMetadata = new HashMap<>(item.getMetadata() != null ? item.getMetadata() : Map.of());

        String domain = stripWww(targetUri.getHost().toLowerCase(Locale.ROOT));
        mergedMetadata.put("domain", domain);

        String title = extractTitle(document);
        if (title != null) {
            mergedMetadata.put("title", truncate(title, MAX_TITLE_LENGTH));
        }

        String description = extractDescription(document);
        if (description != null) {
            mergedMetadata.put("description", truncate(description, MAX_DESCRIPTION_LENGTH));
        }

        String faviconUrl = extractFaviconUrl(document, targetUri);
        if (faviconUrl != null) {
            mergedMetadata.put("faviconUrl", faviconUrl);
        }

        item.setMetadata(mergedMetadata);
        ClipItem saved = clipItemRepository.save(item);
        updatePublisher.publish(ClipUpdateEvent.fromItem("ENRICHED", saved));
    }

    private boolean isRedirectStatus(int statusCode) {
        return statusCode == 301 || statusCode == 302 || statusCode == 303 || statusCode == 307 || statusCode == 308;
    }

    private String extractTitle(Document document) {
        Element ogTitle = document.selectFirst("meta[property=og:title]");
        String candidate = ogTitle != null ? ogTitle.attr("content") : null;
        if (candidate == null || candidate.isBlank()) {
            candidate = document.title();
        }
        return normalizeBlank(candidate);
    }

    private String extractDescription(Document document) {
        Element ogDesc = document.selectFirst("meta[property=og:description]");
        String candidate = ogDesc != null ? ogDesc.attr("content") : null;
        if (candidate == null || candidate.isBlank()) {
            Element metaDesc = document.selectFirst("meta[name=description]");
            candidate = metaDesc != null ? metaDesc.attr("content") : null;
        }
        return normalizeBlank(candidate);
    }

    private String extractFaviconUrl(Document document, URI baseUri) {
        Element iconLink = document.selectFirst("link[rel~=(?i)^(shortcut )?icon]");
        if (iconLink != null) {
            String href = normalizeBlank(iconLink.attr("href"));
            if (href != null) {
                try {
                    URI resolved = baseUri.resolve(href);
                    String scheme = resolved.getScheme();
                    if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
                        return resolved.toString();
                    }
                } catch (IllegalArgumentException ignored) {
                    // Fall back to /favicon.ico below
                }
            }
        }
        return baseUri.getScheme() + "://" + baseUri.getAuthority() + "/favicon.ico";
    }

    private String normalizeBlank(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String truncate(String value, int maxLength) {
        if (value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength - 3).trim() + "...";
    }

    private String stripWww(String host) {
        return host.startsWith("www.") ? host.substring(4) : host;
    }
}
