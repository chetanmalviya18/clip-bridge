package com.clipbridge.vault.clip;

import com.clipbridge.vault.security.ClipBridgePrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Authenticated media retrieval endpoint serving user-owned screenshot attachments.
 */
@RestController
@RequestMapping("/api/v1/clips")
@RequiredArgsConstructor
@Tag(name = "Clips Media", description = "Retrieve user-owned screenshot attachments")
public class ClipMediaController {

    private final MediaStorageService mediaStorageService;

    @GetMapping("/{clipUuid}/image")
    @Operation(summary = "Download screenshot attachment owned by the authenticated user")
    public ResponseEntity<byte[]> getClipImage(
            @AuthenticationPrincipal ClipBridgePrincipal principal,
            @PathVariable UUID clipUuid
    ) {
        ClipAttachment attachment = mediaStorageService.getMediaForUser(clipUuid, principal.userId());
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(attachment.getMimeType()))
                .cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS).cachePrivate())
                .body(attachment.getData());
    }
}
