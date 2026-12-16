package com.clipbridge.agent.config;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Runtime defaults and bounds for the ClipBridge Desktop Agent.
 */
public record AgentConfig(
        String serverUrl,
        long pollIntervalMs,
        int maxTextBytes,
        int maxImageBytes,
        Path credentialsPath
) {
    public static final String DEFAULT_SERVER_URL = "http://localhost:8081";
    public static final long DEFAULT_POLL_INTERVAL_MS = 350L;
    public static final int DEFAULT_MAX_TEXT_BYTES = 100 * 1024;
    public static final int DEFAULT_MAX_IMAGE_BYTES = 2 * 1024 * 1024;

    public static AgentConfig defaults() {
        Path defaultCreds = Paths.get(System.getProperty("user.home"), ".clipbridge", "credentials.json");
        return new AgentConfig(
                DEFAULT_SERVER_URL,
                DEFAULT_POLL_INTERVAL_MS,
                DEFAULT_MAX_TEXT_BYTES,
                DEFAULT_MAX_IMAGE_BYTES,
                defaultCreds
        );
    }
}
