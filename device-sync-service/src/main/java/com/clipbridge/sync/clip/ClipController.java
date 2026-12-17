package com.clipbridge.sync.clip;

import com.clipbridge.sync.clip.dto.ClipPushResponse;
import com.clipbridge.sync.clip.dto.ClipUploadResponse;
import com.clipbridge.sync.clip.dto.PushClipRequest;
import com.clipbridge.sync.security.ClipBridgePrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * REST endpoints for ingesting text clips and <= 2 MB screenshots for real-time sync.
 */
@RestController
@RequestMapping("/api/v1/clips")
@RequiredArgsConstructor
@Tag(name = "Clip Ingestion", description = "Push text/URL/code clips or upload <= 2 MB screenshots")
public class ClipController {

    private final ClipIngestService clipIngestService;

    @PostMapping("/push")
    @Operation(summary = "Push a text, URL, code, or command clip to paired devices")
    public ResponseEntity<ClipPushResponse> pushClip(
            @AuthenticationPrincipal ClipBridgePrincipal principal,
            @Valid @RequestBody PushClipRequest request
    ) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(clipIngestService.pushClip(principal, request));
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Upload a <= 2 MB PNG/JPEG/WebP screenshot to paired devices")
    public ResponseEntity<ClipUploadResponse> uploadScreenshot(
            @AuthenticationPrincipal ClipBridgePrincipal principal,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "targetDeviceUuid", required = false) String targetDeviceUuid
    ) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(clipIngestService.uploadScreenshot(principal, file, targetDeviceUuid));
    }
}
