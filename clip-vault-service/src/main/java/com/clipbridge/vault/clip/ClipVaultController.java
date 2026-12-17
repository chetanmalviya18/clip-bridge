package com.clipbridge.vault.clip;

import com.clipbridge.vault.clip.dto.ClipResponse;
import com.clipbridge.vault.clip.dto.PageResponse;
import com.clipbridge.vault.clip.dto.UpdateClipPinRequest;
import com.clipbridge.vault.clip.dto.UpdateClipStatusRequest;
import com.clipbridge.vault.security.ClipBridgePrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Authenticated REST controller for querying, searching, updating lifecycle, and deleting clips.
 */
@RestController
@RequestMapping("/api/v1/clips")
@RequiredArgsConstructor
@Tag(name = "Clip Vault", description = "Search persistent clips, manage lifecycle states, pin, and delete")
public class ClipVaultController {

    private final ClipVaultService clipVaultService;

    @GetMapping
    @Operation(summary = "List and search user-owned clips with pagination and filters")
    public PageResponse<ClipResponse> listClips(
            @AuthenticationPrincipal ClipBridgePrincipal principal,
            @RequestParam(required = false) ClipStatus status,
            @RequestParam(required = false) ClipContentType type,
            @RequestParam(required = false) Boolean isOverdue,
            @RequestParam(required = false) Boolean isPinned,
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return clipVaultService.listClips(
                principal.userId(),
                status,
                type,
                isOverdue,
                isPinned,
                query,
                page,
                size
        );
    }

    @PatchMapping("/{clipUuid}/status")
    @Operation(summary = "Update clip lifecycle status (UNOPENED, OPENED, APPLIED, ARCHIVED)")
    public ClipResponse updateStatus(
            @AuthenticationPrincipal ClipBridgePrincipal principal,
            @PathVariable UUID clipUuid,
            @Valid @RequestBody UpdateClipStatusRequest request
    ) {
        return clipVaultService.updateStatus(clipUuid, principal.userId(), request.status());
    }

    @PatchMapping("/{clipUuid}/pin")
    @Operation(summary = "Pin or unpin a clip item")
    public ClipResponse updatePin(
            @AuthenticationPrincipal ClipBridgePrincipal principal,
            @PathVariable UUID clipUuid,
            @Valid @RequestBody UpdateClipPinRequest request
    ) {
        return clipVaultService.updatePin(clipUuid, principal.userId(), request.pinned());
    }

    @DeleteMapping("/{clipUuid}")
    @Operation(summary = "Delete a clip and any binary attachment owned by the user")
    public ResponseEntity<Void> deleteClip(
            @AuthenticationPrincipal ClipBridgePrincipal principal,
            @PathVariable UUID clipUuid
    ) {
        clipVaultService.deleteClip(clipUuid, principal.userId());
        return ResponseEntity.noContent().build();
    }
}
