package com.clipbridge.vault.clip;

import com.clipbridge.vault.clip.dto.InternalMediaResponse;
import com.clipbridge.vault.common.ForbiddenException;
import com.clipbridge.vault.common.ResourceNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MediaStorageServiceTest {

    private static final byte[] VALID_PNG = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00};

    @Mock
    private ClipItemRepository clipItemRepository;

    @Mock
    private ClipAttachmentRepository attachmentRepository;

    private MediaStorageService service;

    @BeforeEach
    void setUp() {
        service = new MediaStorageService(clipItemRepository, attachmentRepository);
    }

    @Test
    void rejectsSpoofedMagicBytesAndOversizedFiles() {
        UUID clipUuid = UUID.randomUUID();
        MockMultipartFile spoofed = new MockMultipartFile(
                "file", "fake.png", "image/png", "not-actually-a-png".getBytes()
        );
        assertThrows(IllegalArgumentException.class,
                () -> service.saveMedia(clipUuid, 1L, "dev-1", null, "hash", spoofed));

        byte[] oversized = new byte[MediaStorageService.MAX_IMAGE_BYTES + 1];
        MockMultipartFile tooBig = new MockMultipartFile("file", "big.png", "image/png", oversized);
        assertThrows(IllegalArgumentException.class,
                () -> service.saveMedia(clipUuid, 1L, "dev-1", null, "hash", tooBig));
    }

    @Test
    void savesValidPngAndEnforcesOwnershipOnRetrieval() {
        UUID clipUuid = UUID.randomUUID();
        MockMultipartFile png = new MockMultipartFile("file", "shot.png", "image/png", VALID_PNG);
        when(clipItemRepository.existsByClipUuid(clipUuid)).thenReturn(false);

        InternalMediaResponse res = service.saveMedia(clipUuid, 42L, "dev-1", null, "hash123", png);

        assertEquals("/api/v1/clips/" + clipUuid + "/image", res.imageUrl());
        assertEquals("image/png", res.mimeType());
        verify(clipItemRepository).saveAndFlush(any(ClipItem.class));
        verify(attachmentRepository).save(any(ClipAttachment.class));

        ClipAttachment stored = ClipAttachment.builder()
                .clipUuid(clipUuid)
                .userId(42L)
                .mimeType("image/png")
                .sizeBytes(VALID_PNG.length)
                .data(VALID_PNG)
                .build();
        when(attachmentRepository.findById(clipUuid)).thenReturn(Optional.of(stored));

        assertEquals(42L, service.getMediaForUser(clipUuid, 42L).getUserId());
        assertThrows(ForbiddenException.class, () -> service.getMediaForUser(clipUuid, 99L));
        when(attachmentRepository.findById(any())).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> service.getMediaForUser(UUID.randomUUID(), 42L));
    }
}
