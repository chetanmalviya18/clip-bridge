package com.clipbridge.vault.clip;

import com.clipbridge.vault.clip.dto.ClipCreatedEvent;
import com.clipbridge.vault.enrichment.UrlEnrichmentService;
import io.swagger.v3.oas.annotations.Hidden;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

/**
 * Service-to-service endpoint called by device-sync-service to persist text/URL/code/command events.
 */
@RestController
@RequestMapping("/internal/clips")
@RequiredArgsConstructor
@Hidden
@Slf4j
public class InternalEventController {

    private final ClipPersistenceService clipPersistenceService;
    private final UrlEnrichmentService urlEnrichmentService;

    @PostMapping("/events")
    public ResponseEntity<Void> ingestEvent(@RequestBody ClipCreatedEvent event) {
        Optional<ClipItem> saved = clipPersistenceService.persistIfAbsent(event);
        saved.ifPresent(item -> {
            log.info(
                    "Ingested clip via internal HTTP clipUuid={} userId={} type={}",
                    item.getClipUuid(),
                    item.getUserId(),
                    item.getContentType()
            );
            if (item.getContentType() == ClipContentType.URL) {
                urlEnrichmentService.enrichAsync(item.getClipUuid());
            }
        });
        return ResponseEntity.accepted().build();
    }
}
