package com.clipbridge.vault.watchdog;

import com.clipbridge.vault.clip.ClipContentType;
import com.clipbridge.vault.clip.ClipItem;
import com.clipbridge.vault.clip.ClipItemRepository;
import com.clipbridge.vault.clip.ClipStatus;
import com.clipbridge.vault.clip.RedisClipUpdatePublisher;
import com.clipbridge.vault.clip.dto.ClipUpdateEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ForgottenLinkWatchdogTest {

    @Mock
    private ClipItemRepository clipItemRepository;

    @Mock
    private RedisClipUpdatePublisher updatePublisher;

    private ForgottenLinkWatchdog watchdog;

    @BeforeEach
    void setUp() {
        watchdog = new ForgottenLinkWatchdog(clipItemRepository, updatePublisher);
    }

    @Test
    void marksOverdueCandidatesAndPublishesAlertOnce() {
        UUID clipUuid = UUID.randomUUID();
        ClipItem candidate = ClipItem.builder()
                .clipUuid(clipUuid)
                .userId(9L)
                .sourceDeviceUuid("dev-1")
                .contentType(ClipContentType.URL)
                .rawContent("https://example.com/job")
                .contentHash("hash")
                .status(ClipStatus.UNOPENED)
                .overdue(false)
                .createdAt(Instant.now().minus(25, ChronoUnit.HOURS))
                .build();

        when(clipItemRepository.findOverdueCandidates(any(Instant.class))).thenReturn(List.of(candidate));
        when(clipItemRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        int count = watchdog.flagOverdueLinks();

        assertEquals(1, count);
        assertTrue(candidate.isOverdue());

        ArgumentCaptor<ClipUpdateEvent> captor = ArgumentCaptor.forClass(ClipUpdateEvent.class);
        verify(updatePublisher).publish(captor.capture());
        assertEquals("OVERDUE", captor.getValue().eventType());
        assertEquals(clipUuid, captor.getValue().clipUuid());
        assertTrue(captor.getValue().overdue());
    }

    @Test
    void doesNothingWhenNoOverdueCandidatesFound() {
        when(clipItemRepository.findOverdueCandidates(any(Instant.class))).thenReturn(List.of());

        int count = watchdog.flagOverdueLinks();

        assertEquals(0, count);
        verifyNoInteractions(updatePublisher);
    }
}
