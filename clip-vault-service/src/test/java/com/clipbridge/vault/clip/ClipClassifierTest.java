package com.clipbridge.vault.clip;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClipClassifierTest {

    private final ClipClassifier classifier = new ClipClassifier();

    @Test
    void classifiesJobBoardUrlAndExtractsDomainAndJobTag() {
        ClipClassifier.ClassifiedClip result = classifier.classify(
                ClipContentType.TEXT,
                "https://www.linkedin.com/jobs/view/4123456789",
                null
        );

        assertEquals(ClipContentType.URL, result.contentType());
        assertEquals("linkedin.com", result.metadata().get("domain"));
        assertEquals(List.of("Job"), result.metadata().get("tags"));
    }

    @Test
    void classifiesStandardUrlWithoutJobTag() {
        ClipClassifier.ClassifiedClip result = classifier.classify(
                ClipContentType.URL,
                "https://spring.io/projects/spring-boot",
                Map.of("custom", "yes")
        );

        assertEquals(ClipContentType.URL, result.contentType());
        assertEquals("spring.io", result.metadata().get("domain"));
        assertFalse(result.metadata().containsKey("tags"));
        assertEquals("yes", result.metadata().get("custom"));
    }

    @Test
    void classifiesCliCommandWithLineCount() {
        ClipClassifier.ClassifiedClip result = classifier.classify(
                ClipContentType.TEXT,
                "docker compose up -d",
                null
        );

        assertEquals(ClipContentType.COMMAND, result.contentType());
        assertEquals(1, result.metadata().get("lineCount"));
    }

    @Test
    void classifiesMultiLineCodeSnippetWithLanguageHint() {
        String javaSnippet = """
                public class Hello {
                    public static void main(String[] args) {
                        System.out.println("ClipBridge");
                    }
                }
                """;
        ClipClassifier.ClassifiedClip result = classifier.classify(
                ClipContentType.TEXT,
                javaSnippet,
                null
        );

        assertEquals(ClipContentType.CODE, result.contentType());
        assertEquals("java", result.metadata().get("language"));
        assertTrue((int) result.metadata().get("lineCount") >= 4);
    }

    @Test
    void preservesImageHintAndFallsBackToTextForProse() {
        ClipClassifier.ClassifiedClip imageResult = classifier.classify(
                ClipContentType.IMAGE,
                "/api/v1/clips/abc/image",
                Map.of("mimeType", "image/png")
        );
        assertEquals(ClipContentType.IMAGE, imageResult.contentType());
        assertEquals("image/png", imageResult.metadata().get("mimeType"));

        ClipClassifier.ClassifiedClip textResult = classifier.classify(
                ClipContentType.TEXT,
                "Remember to update the resume before tomorrow morning",
                null
        );
        assertEquals(ClipContentType.TEXT, textResult.contentType());
    }
}
