package com.clipbridge.vault.clip;

import com.clipbridge.vault.clip.dto.InternalMediaResponse;
import io.swagger.v3.oas.annotations.Hidden;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

/**
 * Service-to-service endpoint called by device-sync-service to store <= 2 MB screenshots atomically.
 */
@RestController
@RequestMapping("/internal/clips")
@RequiredArgsConstructor
@Hidden
public class InternalMediaController {

    private final MediaStorageService mediaStorageService;

    @PostMapping(value = "/media", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<InternalMediaResponse> storeMedia(
            @RequestParam UUID clipUuid,
            @RequestParam Long userId,
            @RequestParam String sourceDeviceUuid,
            @RequestParam(required = false) String targetDeviceUuid,
            @RequestParam String contentHash,
            @RequestParam("file") MultipartFile file
    ) {
        InternalMediaResponse response = mediaStorageService.saveMedia(
                clipUuid,
                userId,
                sourceDeviceUuid,
                targetDeviceUuid,
                contentHash,
                file
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
}
