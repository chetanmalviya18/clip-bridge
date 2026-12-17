package com.clipbridge.vault.enrichment;

import com.clipbridge.vault.clip.ClipContentType;
import com.clipbridge.vault.clip.ClipItem;
import com.clipbridge.vault.clip.ClipItemRepository;
import com.clipbridge.vault.clip.ClipStatus;
import com.clipbridge.vault.clip.RedisClipUpdatePublisher;
import com.clipbridge.vault.clip.dto.ClipUpdateEvent;
import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.net.InetAddress;
import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UrlEnrichmentServiceTest {

    @Mock
    private ClipItemRepository clipItemRepository;

    @Mock
    private DocumentFetcher documentFetcher;

    @Mock
    private RedisClipUpdatePublisher updatePublisher;

    private SsrfValidator ssrfValidator;
    private UrlEnrichmentService service;

    @BeforeEach
    void setUp() {
        ssrfValidator = new SsrfValidator(host -> switch (host) {
            case "127.0.0.1", "localhost" -> new InetAddress[]{InetAddress.getByAddress(host, new byte[]{127, 0, 0, 1})};
            default -> new InetAddress[]{InetAddress.getByAddress(host, new byte[]{93, (byte) 184, (byte) 216, 34})};
        });
        service = new UrlEnrichmentService(clipItemRepository, ssrfValidator, documentFetcher, updatePublisher);
    }

    @Test
    void extractsOpenGraphMetadataAndPublishesEnrichedEvent() throws Exception {
        UUID clipUuid = UUID.randomUUID();
        ClipItem item = ClipItem.builder()
                .clipUuid(clipUuid)
                .userId(42L)
                .sourceDeviceUuid("dev-1")
                .contentType(ClipContentType.URL)
                .rawContent("https://www.example.com/jobs/java")
                .contentHash("hash")
                .status(ClipStatus.UNOPENED)
                .metadata(new HashMap<>(Map.of("tags", List.of("Job"))))
                .build();

        String longDesc = "Spring Boot Java 21 backend role ".repeat(15);
        Document doc = Jsoup.parse("""
                <html>
                  <head>
                    <title>Fallback Title</title>
                    <meta property="og:title" content="Java Backend Engineer | Example" />
                    <meta property="og:description" content="%s" />
                    <link rel="icon" href="/assets/icon.png" />
                  </head>
                  <body></body>
                </html>
                """.formatted(longDesc), "https://www.example.com/jobs/java");

        Connection.Response response = mock(Connection.Response.class);
        when(response.statusCode()).thenReturn(200);
        when(response.parse()).thenReturn(doc);

        when(clipItemRepository.findByClipUuid(clipUuid)).thenReturn(Optional.of(item));
        when(documentFetcher.fetch(URI.create("https://www.example.com/jobs/java"))).thenReturn(response);
        when(clipItemRepository.save(any(ClipItem.class))).thenAnswer(inv -> inv.getArgument(0));

        service.enrichAsync(clipUuid);

        ArgumentCaptor<ClipItem> savedCaptor = ArgumentCaptor.forClass(ClipItem.class);
        verify(clipItemRepository).save(savedCaptor.capture());
        Map<String, Object> metadata = savedCaptor.getValue().getMetadata();

        assertEquals("example.com", metadata.get("domain"));
        assertEquals("Java Backend Engineer | Example", metadata.get("title"));
        assertEquals("https://www.example.com/assets/icon.png", metadata.get("faviconUrl"));
        assertEquals(List.of("Job"), metadata.get("tags"));
        assertTrue(metadata.get("description").toString().length() <= 300);

        ArgumentCaptor<ClipUpdateEvent> eventCaptor = ArgumentCaptor.forClass(ClipUpdateEvent.class);
        verify(updatePublisher).publish(eventCaptor.capture());
        assertEquals("ENRICHED", eventCaptor.getValue().eventType());
        assertEquals(clipUuid, eventCaptor.getValue().clipUuid());
    }

    @Test
    void blocksRedirectToLocalhostWithoutFollowing() throws Exception {
        UUID clipUuid = UUID.randomUUID();
        ClipItem item = ClipItem.builder()
                .clipUuid(clipUuid)
                .userId(42L)
                .sourceDeviceUuid("dev-1")
                .contentType(ClipContentType.URL)
                .rawContent("https://example.com/redirect")
                .contentHash("hash")
                .status(ClipStatus.UNOPENED)
                .metadata(new HashMap<>())
                .build();

        Connection.Response redirectResponse = mock(Connection.Response.class);
        when(redirectResponse.statusCode()).thenReturn(302);
        when(redirectResponse.header("Location")).thenReturn("http://127.0.0.1:8081/internal");

        when(clipItemRepository.findByClipUuid(clipUuid)).thenReturn(Optional.of(item));
        when(documentFetcher.fetch(URI.create("https://example.com/redirect"))).thenReturn(redirectResponse);

        service.enrichAsync(clipUuid);

        verify(documentFetcher, never()).fetch(URI.create("http://127.0.0.1:8081/internal"));
        verify(clipItemRepository, never()).save(any());
        verifyNoInteractions(updatePublisher);
    }
}
