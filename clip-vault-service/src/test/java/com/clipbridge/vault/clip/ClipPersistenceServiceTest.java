package com.clipbridge.vault.clip;

import com.clipbridge.vault.kafka.dto.ClipCreatedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ClipPersistenceServiceTest {

    @Mock
    private ClipItemRepository clipItemRepository;

    private ClipPersistenceService service;

    @BeforeEach
    void setUp() {
        service = new ClipPersistenceService(clipItemRepository, new ClipClassifier());
    }

    @Test
    void skipsDuplicateOrPrePersistedClipUuidIdempotently() {
        UUID clipUuid = UUID.randomUUID();
        ClipCreatedEvent event = new ClipCreatedEvent(
                clipUuid, 42L, "dev-1", null, ClipContentType.IMAGE,
                "/api/v1/clips/" + clipUuid + "/image", "hash123", Map.of(), Instant.now()
        );
        when(clipItemRepository.existsByClipUuid(clipUuid)).thenReturn(true);

        Optional<ClipItem> result = service.persistIfAbsent(event);

        assertTrue(result.isEmpty());
        verify(clipItemRepository, never()).save(any());
    }

    @Test
    void persistsNewClassifiedClipItem() {
        UUID clipUuid = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-12-17T08:00:00Z");
        ClipCreatedEvent event = new ClipCreatedEvent(
                clipUuid, 7L, "dev-mobile", "dev-laptop", ClipContentType.TEXT,
                "https://www.indeed.com/viewjob?jk=abc", "sha256hex", null, createdAt
        );
        when(clipItemRepository.existsByClipUuid(clipUuid)).thenReturn(false);
        when(clipItemRepository.save(any(ClipItem.class))).thenAnswer(inv -> inv.getArgument(0));

        Optional<ClipItem> result = service.persistIfAbsent(event);

        assertTrue(result.isPresent());
        ArgumentCaptor<ClipItem> captor = ArgumentCaptor.forClass(ClipItem.class);
        verify(clipItemRepository).save(captor.capture());

        ClipItem saved = captor.getValue();
        assertEquals(clipUuid, saved.getClipUuid());
        assertEquals(7L, saved.getUserId());
        assertEquals(ClipContentType.URL, saved.getContentType());
        assertEquals(ClipStatus.UNOPENED, saved.getStatus());
        assertFalse(saved.isPinned());
        assertFalse(saved.isOverdue());
        assertEquals("indeed.com", saved.getMetadata().get("domain"));
        assertEquals(List.of("Job"), saved.getMetadata().get("tags"));
        assertEquals(createdAt, saved.getCreatedAt());
    }

    @Test
    void rejectsNullRequiredFields() {
        ClipCreatedEvent invalid = new ClipCreatedEvent(
                null, 7L, "dev-1", null, ClipContentType.TEXT, "hello", "hash", null, Instant.now()
        );
        assertThrows(IllegalArgumentException.class, () -> service.persistIfAbsent(invalid));
    }
}
