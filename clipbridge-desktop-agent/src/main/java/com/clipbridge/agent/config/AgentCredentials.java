package com.clipbridge.agent.config;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Local device credentials and sync preferences persisted in ~/.clipbridge/credentials.json.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AgentCredentials(
        String deviceUuid,
        String deviceToken,
        String deviceName,
        Long userId,
        String serverUrl,
        boolean autoCopyEnabled,
        boolean autoOpenUrls
) {

    public boolean isPaired() {
        return deviceUuid != null && !deviceUuid.isBlank()
                && deviceToken != null && !deviceToken.isBlank();
    }

    public AgentCredentials withPreferences(boolean autoCopy, boolean autoOpen) {
        return new AgentCredentials(deviceUuid, deviceToken, deviceName, userId, serverUrl, autoCopy, autoOpen);
    }

    public AgentCredentials withServerUrl(String updatedServerUrl) {
        return new AgentCredentials(deviceUuid, deviceToken, deviceName, userId, updatedServerUrl, autoCopyEnabled, autoOpenUrls);
    }

    public AgentCredentials withoutToken(String targetServerUrl) {
        return new AgentCredentials(deviceUuid, null, deviceName, null, targetServerUrl, autoCopyEnabled, autoOpenUrls);
    }
}
