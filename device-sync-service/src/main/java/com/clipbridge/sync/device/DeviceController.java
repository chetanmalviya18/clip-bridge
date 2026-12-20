package com.clipbridge.sync.device;

import com.clipbridge.sync.device.dto.DevicePreferencesRequest;
import com.clipbridge.sync.device.dto.DeviceResponse;
import com.clipbridge.sync.device.dto.DeviceTokenResponse;
import com.clipbridge.sync.device.dto.PairDeviceRequest;
import com.clipbridge.sync.device.dto.PairingCodeResponse;
import com.clipbridge.sync.device.dto.RegisterCurrentDeviceRequest;
import com.clipbridge.sync.security.ClipBridgePrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;

/**
 * REST endpoints for 6-digit device pairing, listing, preference updates, and revocation.
 */
@RestController
@RequestMapping("/api/v1/devices")
@RequiredArgsConstructor
@Tag(name = "Devices", description = "6-digit pairing, device preferences, and revocation")
public class DeviceController {

    private final DevicePairingService pairingService;

    @PostMapping("/pairing-code")
    @Operation(summary = "Generate a single-use 6-digit pairing code (valid 300s)")
    public ResponseEntity<PairingCodeResponse> generatePairingCode(
            @AuthenticationPrincipal ClipBridgePrincipal principal
    ) {
        return ResponseEntity.ok(pairingService.generatePairingCode(principal.userId()));
    }

    @PostMapping("/pair")
    @Operation(summary = "Pair a new device using an ephemeral 6-digit code")
    public ResponseEntity<DeviceTokenResponse> pairDevice(
            @Valid @RequestBody PairDeviceRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(pairingService.pairWithCode(request, extractClientIp(httpRequest)));
    }

    @PostMapping("/register-current")
    @Operation(summary = "Register the currently authenticated browser/client as a paired device")
    public ResponseEntity<DeviceTokenResponse> registerCurrentDevice(
            @AuthenticationPrincipal ClipBridgePrincipal principal,
            @Valid @RequestBody RegisterCurrentDeviceRequest request
    ) {
        return ResponseEntity.ok(pairingService.registerCurrentDevice(principal.userId(), request));
    }

    @GetMapping
    @Operation(summary = "List all registered devices for the authenticated user")
    public ResponseEntity<List<DeviceResponse>> listDevices(
            @AuthenticationPrincipal ClipBridgePrincipal principal
    ) {
        return ResponseEntity.ok(pairingService.listDevices(principal.userId()));
    }

    @PatchMapping("/{deviceUuid}/preferences")
    @Operation(summary = "Update auto-copy and auto-open preferences for a paired device")
    public ResponseEntity<DeviceResponse> updatePreferences(
            @AuthenticationPrincipal ClipBridgePrincipal principal,
            @PathVariable String deviceUuid,
            @Valid @RequestBody DevicePreferencesRequest request
    ) {
        return ResponseEntity.ok(pairingService.updatePreferences(principal.userId(), deviceUuid, request));
    }

    @DeleteMapping("/{deviceUuid}")
    @Operation(summary = "Revoke and remove a paired device")
    public ResponseEntity<Void> revokeDevice(
            @AuthenticationPrincipal ClipBridgePrincipal principal,
            @PathVariable String deviceUuid
    ) {
        pairingService.revokeDevice(principal.userId(), deviceUuid);
        return ResponseEntity.noContent().build();
    }

    private String extractClientIp(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        if (isTrustedProxy(remoteAddr)) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                String[] parts = forwarded.split(",");
                String rightmost = parts[parts.length - 1].trim();
                if (!rightmost.isEmpty()) {
                    return rightmost;
                }
            }
            String realIp = request.getHeader("X-Real-IP");
            if (realIp != null && !realIp.isBlank()) {
                return realIp.trim();
            }
        }
        return remoteAddr != null && !remoteAddr.isBlank() ? remoteAddr : "unknown";
    }

    private boolean isTrustedProxy(String remoteAddr) {
        if (remoteAddr == null || remoteAddr.isBlank()) {
            return false;
        }
        try {
            InetAddress addr = InetAddress.getByName(remoteAddr);
            return addr.isLoopbackAddress() || addr.isSiteLocalAddress() || addr.isLinkLocalAddress();
        } catch (UnknownHostException ex) {
            return false;
        }
    }
}
