package com.clipbridge.vault.clip;

import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Deterministic classifier and initial metadata extractor for incoming clipboard items.
 */
@Component
public class ClipClassifier {

    private static final List<String> JOB_BOARD_MARKERS = List.of(
            "linkedin.com/jobs",
            "indeed.",
            "naukri.com",
            "greenhouse.io",
            "lever.co",
            "wellfound.com"
    );

    private static final Pattern COMMAND_PREFIX_PATTERN = Pattern.compile(
            "^(?:docker|git|mvn|npm|npx|pnpm|yarn|kubectl|curl|ssh|sudo|psql|redis-cli|chmod|export|pip|python|java)(?:\\s|$).*"
    );

    private static final Pattern LINE_SPLIT_PATTERN = Pattern.compile("\\R");

    /**
     * Result of classifying a clipboard payload with enriched initial metadata.
     */
    public record ClassifiedClip(ClipContentType contentType, Map<String, Object> metadata) {
    }

    public ClassifiedClip classify(ClipContentType hintedType, String rawContent, Map<String, Object> incomingMetadata) {
        Map<String, Object> metadata = incomingMetadata != null ? new HashMap<>(incomingMetadata) : new HashMap<>();

        if (hintedType == ClipContentType.IMAGE) {
            return new ClassifiedClip(ClipContentType.IMAGE, metadata);
        }

        String trimmed = rawContent == null ? "" : rawContent.trim();

        if (hintedType == ClipContentType.URL || isHttpUrl(trimmed)) {
            enrichUrlMetadata(trimmed, metadata);
            return new ClassifiedClip(ClipContentType.URL, metadata);
        }

        if (hintedType == ClipContentType.COMMAND || isCliCommand(trimmed)) {
            metadata.put("lineCount", countLines(trimmed));
            return new ClassifiedClip(ClipContentType.COMMAND, metadata);
        }

        if (hintedType == ClipContentType.CODE || looksLikeCode(trimmed)) {
            metadata.put("lineCount", countLines(trimmed));
            metadata.putIfAbsent("language", detectLanguage(trimmed));
            return new ClassifiedClip(ClipContentType.CODE, metadata);
        }

        return new ClassifiedClip(ClipContentType.TEXT, metadata);
    }

    private boolean isHttpUrl(String value) {
        if (value.isEmpty() || containsWhitespace(value)) {
            return false;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        return (lower.startsWith("http://") || lower.startsWith("https://")) && parseUriHost(value) != null;
    }

    private void enrichUrlMetadata(String rawUrl, Map<String, Object> metadata) {
        URI uri = tryParseUri(rawUrl);
        if (uri == null || uri.getHost() == null || uri.getHost().isBlank()) {
            return;
        }

        String domain = stripWww(uri.getHost().toLowerCase(Locale.ROOT));
        metadata.put("domain", domain);

        String path = uri.getRawPath() == null ? "" : uri.getRawPath().toLowerCase(Locale.ROOT);
        String candidate = domain + path;
        if (JOB_BOARD_MARKERS.stream().anyMatch(candidate::contains)) {
            addTag(metadata, "Job");
        }
    }

    private void addTag(Map<String, Object> metadata, String tag) {
        Set<String> tags = new LinkedHashSet<>();
        Object existing = metadata.get("tags");
        if (existing instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                if (item != null) {
                    tags.add(item.toString());
                }
            }
        }
        tags.add(tag);
        metadata.put("tags", new ArrayList<>(tags));
    }

    private boolean isCliCommand(String trimmed) {
        if (trimmed.isEmpty()) {
            return false;
        }
        String[] lines = LINE_SPLIT_PATTERN.split(trimmed);
        if (lines.length > 3) {
            return false;
        }
        String firstLine = lines[0].trim();
        return COMMAND_PREFIX_PATTERN.matcher(firstLine).matches() || firstLine.startsWith("./");
    }

    private boolean looksLikeCode(String trimmed) {
        if (trimmed.isEmpty()) {
            return false;
        }
        String[] lines = LINE_SPLIT_PATTERN.split(trimmed);
        boolean hasCodeTokens = trimmed.contains("public class ")
                || trimmed.contains("public interface ")
                || trimmed.contains("package com.")
                || trimmed.contains("import java.")
                || trimmed.contains("def ")
                || trimmed.contains("function ")
                || trimmed.contains("=>")
                || trimmed.contains("const ")
                || containsSqlKeywords(trimmed);

        if (lines.length >= 2) {
            return hasCodeTokens
                    || (trimmed.contains("{") && trimmed.contains("}"))
                    || trimmed.contains(";\n")
                    || trimmed.contains(";\r\n");
        }
        return hasCodeTokens;
    }

    private String detectLanguage(String trimmed) {
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (trimmed.contains("public class ") || trimmed.contains("import java.") || trimmed.contains("System.out.")) {
            return "java";
        }
        if (trimmed.contains("def ") || (trimmed.contains("import ") && !trimmed.contains(";"))) {
            return "python";
        }
        if (containsSqlKeywords(trimmed)) {
            return "sql";
        }
        if (lower.contains("interface ") || trimmed.contains(": string") || trimmed.contains("const ") || trimmed.contains("=>")) {
            return "typescript";
        }
        return "code";
    }

    private boolean containsSqlKeywords(String value) {
        String upper = value.toUpperCase(Locale.ROOT);
        return (upper.contains("SELECT ") && upper.contains(" FROM "))
                || upper.contains("CREATE TABLE ")
                || upper.contains("INSERT INTO ");
    }

    private int countLines(String trimmed) {
        return trimmed.isEmpty() ? 0 : LINE_SPLIT_PATTERN.split(trimmed, -1).length;
    }

    private boolean containsWhitespace(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isWhitespace(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private String parseUriHost(String rawUrl) {
        URI uri = tryParseUri(rawUrl);
        return uri == null ? null : uri.getHost();
    }

    private URI tryParseUri(String rawUrl) {
        try {
            return URI.create(rawUrl);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private String stripWww(String host) {
        return host.startsWith("www.") ? host.substring(4) : host;
    }
}
