package com.clipbridge.agent.config;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;

/**
 * Runtime defaults, limits, and CLI overrides for the ClipBridge Desktop Agent.
 */
public record AgentConfig(
        String serverUrl,
        String webUrl,
        long pollIntervalMs,
        int maxTextBytes,
        int maxImageBytes,
        Path credentialsPath,
        String pairingCode,
        boolean headless,
        String deviceName
) {
    public static final String DEFAULT_SERVER_URL = "http://localhost:8081";
    public static final String DEFAULT_WEB_URL = "http://localhost:5173";
    public static final long DEFAULT_POLL_INTERVAL_MS = 350L;
    public static final int DEFAULT_MAX_TEXT_BYTES = 100 * 1024;
    public static final int DEFAULT_MAX_IMAGE_BYTES = 2 * 1024 * 1024;

    public AgentConfig(
            String serverUrl,
            long pollIntervalMs,
            int maxTextBytes,
            int maxImageBytes,
            Path credentialsPath
    ) {
        this(
                serverUrl,
                DEFAULT_WEB_URL,
                pollIntervalMs,
                maxTextBytes,
                maxImageBytes,
                credentialsPath,
                null,
                false,
                defaultDeviceName()
        );
    }

    public static AgentConfig defaults() {
        Path defaultCreds = Paths.get(System.getProperty("user.home"), ".clipbridge", "credentials.json");
        return new AgentConfig(
                DEFAULT_SERVER_URL,
                DEFAULT_WEB_URL,
                DEFAULT_POLL_INTERVAL_MS,
                DEFAULT_MAX_TEXT_BYTES,
                DEFAULT_MAX_IMAGE_BYTES,
                defaultCreds,
                null,
                false,
                defaultDeviceName()
        );
    }

    public static AgentConfig fromArgs(String[] args) {
        AgentConfig base = defaults();
        if (args == null || args.length == 0) {
            return base;
        }

        String serverUrl = base.serverUrl();
        String webUrl = base.webUrl();
        Path credentialsPath = base.credentialsPath();
        String pairingCode = base.pairingCode();
        boolean headless = base.headless();
        String deviceName = base.deviceName();

        for (String arg : args) {
            if (arg == null) {
                continue;
            }
            if (arg.startsWith("--server=")) {
                serverUrl = trimTrailingSlash(arg.substring("--server=".length()));
            } else if (arg.startsWith("--web-url=")) {
                webUrl = trimTrailingSlash(arg.substring("--web-url=".length()));
            } else if (arg.startsWith("--pair=")) {
                pairingCode = arg.substring("--pair=".length()).trim();
            } else if (arg.startsWith("--device-name=")) {
                deviceName = arg.substring("--device-name=".length()).trim();
            } else if (arg.startsWith("--credentials=")) {
                credentialsPath = Paths.get(arg.substring("--credentials=".length()).trim());
            } else if ("--headless".equals(arg)) {
                headless = true;
            }
        }

        return new AgentConfig(
                serverUrl,
                webUrl,
                base.pollIntervalMs(),
                base.maxTextBytes(),
                base.maxImageBytes(),
                credentialsPath,
                pairingCode,
                headless,
                deviceName.isBlank() ? defaultDeviceName() : deviceName
        );
    }

    static String defaultDeviceName() {
        String os = System.getProperty("os.name", "Desktop");
        String lower = os.toLowerCase(Locale.ROOT);
        String label = lower.contains("win") ? "Windows"
                : (lower.contains("mac") ? "macOS" : "Linux");
        return "Desktop Agent (" + label + ")";
    }

    private static String trimTrailingSlash(String url) {
        String trimmed = url.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}
