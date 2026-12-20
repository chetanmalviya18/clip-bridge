package com.clipbridge.agent.pairing;

import com.clipbridge.agent.client.ApiClientException;
import com.clipbridge.agent.client.SyncApiClient;
import com.clipbridge.agent.client.dto.DeviceTokenResponse;
import com.clipbridge.agent.config.AgentConfig;
import com.clipbridge.agent.config.AgentCredentials;
import com.clipbridge.agent.config.CredentialsStore;
import com.clipbridge.agent.desktop.BrowserOpener;
import lombok.extern.slf4j.Slf4j;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;

/**
 * Plain, testable pairing coordinator shared by both the CLI --pair flow and Swing pairing window.
 */
@Slf4j
public class PairingService {

    private final SyncApiClient apiClient;
    private final CredentialsStore credentialsStore;

    public PairingService(SyncApiClient apiClient, CredentialsStore credentialsStore) {
        this.apiClient = apiClient;
        this.credentialsStore = credentialsStore;
    }

    public PairingResult pair(String rawServerUrl, String rawWebUrl, String rawCode, String deviceName) {
        String code = rawCode == null ? "" : rawCode.trim();
        if (!code.matches("^\\d{6}$")) {
            return PairingResult.failure("Enter the 6-digit pairing code shown in ClipBridge Web.");
        }

        String normalizedServerUrl = AgentConfig.trimTrailingSlash(rawServerUrl);
        if (normalizedServerUrl == null || BrowserOpener.validateHttpUri(normalizedServerUrl).isEmpty()) {
            return PairingResult.failure("Enter a valid Server URL starting with http:// or https://.");
        }

        String normalizedWebUrl = AgentConfig.trimTrailingSlash(rawWebUrl);

        try {
            String deviceUuid = credentialsStore.ensureDeviceUuid(normalizedServerUrl, deviceName);
            DeviceTokenResponse response = apiClient.pairDevice(
                    normalizedServerUrl,
                    code,
                    deviceName,
                    deviceUuid
            );
            AgentCredentials paired = new AgentCredentials(
                    response.deviceUuid(),
                    response.deviceToken(),
                    response.deviceName(),
                    response.userId(),
                    normalizedServerUrl,
                    true,
                    false,
                    normalizedWebUrl
            );
            credentialsStore.save(paired);
            log.info("Paired desktop agent deviceUuid={} userId={}", paired.deviceUuid(), paired.userId());
            return PairingResult.success(paired);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return PairingResult.failure("Pairing was cancelled.");
        } catch (ApiClientException ex) {
            String userError = mapApiError(ex);
            log.warn("Device pairing rejected with status {}: {}", ex.getStatusCode(), userError);
            return PairingResult.failure(userError);
        } catch (Exception ex) {
            String userError = mapConnectivityError(ex, normalizedServerUrl);
            log.warn("Device pairing failed ({}): {}", ex.getClass().getSimpleName(), userError);
            return PairingResult.failure(userError);
        }
    }

    private static String mapApiError(ApiClientException ex) {
        int status = ex.getStatusCode();
        if (status == 400 || status == 401 || status == 404) {
            return "Wrong or expired pairing code. Generate a new code in ClipBridge Web and try again.";
        }
        if (status == 429) {
            return "Too many pairing attempts. Wait a minute and try again.";
        }
        if (status >= 500) {
            return "ClipBridge server error (HTTP " + status + "). Try again in a moment.";
        }
        String msg = ex.getMessage();
        return (msg != null && !msg.isBlank()) ? msg : ("Pairing failed (HTTP " + status + ").");
    }

    private static String mapConnectivityError(Exception ex, String serverUrl) {
        if (hasCause(ex, UnknownHostException.class) || hasCause(ex, UnresolvedAddressException.class)) {
            return "No network connection or server host not found. Check your internet and try again.";
        }
        if (hasCause(ex, HttpTimeoutException.class) || hasCause(ex, SocketTimeoutException.class)) {
            return "Connection timed out while contacting the server. Check your network and try again.";
        }
        if (hasCause(ex, HttpConnectTimeoutException.class) || hasCause(ex, ConnectException.class)) {
            return "Server unreachable at " + serverUrl + ". Make sure ClipBridge is running or check Advanced -> Server URL.";
        }
        return "Could not reach the server at " + serverUrl + ". Check your network connection and Server URL.";
    }

    private static boolean hasCause(Throwable throwable, Class<? extends Throwable> type) {
        Throwable current = throwable;
        while (current != null) {
            if (type.isInstance(current)) {
                return true;
            }
            if (current.getCause() == current) {
                break;
            }
            current = current.getCause();
        }
        return false;
    }
}
