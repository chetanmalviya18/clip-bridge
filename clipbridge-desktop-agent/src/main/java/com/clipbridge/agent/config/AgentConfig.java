package com.clipbridge.agent.config;

import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

/**
 * Runtime defaults, environment/credentials precedence, and CLI overrides for the ClipBridge Desktop Agent.
 */
@Slf4j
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
    public static final String DEFAULTS_RESOURCE = "/agent-defaults.properties";
    public static final String ENV_SERVER_URL = "CLIPBRIDGE_SERVER_URL";
    public static final String ENV_WEB_URL = "CLIPBRIDGE_WEB_URL";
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
        Properties builtIn = loadBuiltInDefaults();
        String serverUrl = firstNonBlank(builtIn.getProperty("server.url"), DEFAULT_SERVER_URL);
        String webUrl = firstNonBlank(builtIn.getProperty("web.url"), DEFAULT_WEB_URL);
        Path defaultCreds = defaultCredentialsPath();
        return new AgentConfig(
                trimTrailingSlash(serverUrl),
                trimTrailingSlash(webUrl),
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
        CliOverrides cli = parseCliOverrides(args);
        Path credentialsPath = cli.credentialsPath() != null ? cli.credentialsPath() : defaultCredentialsPath();
        Optional<AgentCredentials> saved = new CredentialsStore(credentialsPath).load();
        return resolve(cli, System.getenv(), saved.orElse(null), loadBuiltInDefaults(), credentialsPath);
    }

    public static AgentConfig fromArgs(
            String[] args,
            Map<String, String> env,
            AgentCredentials savedCredentials,
            Properties builtInDefaults
    ) {
        CliOverrides cli = parseCliOverrides(args);
        Path credentialsPath = cli.credentialsPath() != null ? cli.credentialsPath() : defaultCredentialsPath();
        return resolve(
                cli,
                env != null ? env : Map.of(),
                savedCredentials,
                builtInDefaults != null ? builtInDefaults : new Properties(),
                credentialsPath
        );
    }

    public Path lockPath() {
        Path parent = credentialsPath != null ? credentialsPath.getParent() : null;
        return parent != null ? parent.resolve("agent.lock") : Paths.get("agent.lock");
    }

    public AgentConfig withUrls(String updatedServerUrl, String updatedWebUrl) {
        return new AgentConfig(
                trimTrailingSlash(updatedServerUrl),
                trimTrailingSlash(updatedWebUrl),
                pollIntervalMs,
                maxTextBytes,
                maxImageBytes,
                credentialsPath,
                pairingCode,
                headless,
                deviceName
        );
    }

    public static Properties loadBuiltInDefaults() {
        Properties props = new Properties();
        try (InputStream in = AgentConfig.class.getResourceAsStream(DEFAULTS_RESOURCE)) {
            if (in != null) {
                props.load(in);
            }
        } catch (IOException ex) {
            log.warn("Could not load {}: {}", DEFAULTS_RESOURCE, ex.getMessage());
        }
        return props;
    }

    private static AgentConfig resolve(
            CliOverrides cli,
            Map<String, String> env,
            AgentCredentials saved,
            Properties builtInDefaults,
            Path credentialsPath
    ) {
        String serverUrl = firstNonBlank(
                cli.serverUrl(),
                env.get(ENV_SERVER_URL),
                saved != null ? saved.serverUrl() : null,
                builtInDefaults.getProperty("server.url"),
                DEFAULT_SERVER_URL
        );

        String webUrl = firstNonBlank(
                cli.webUrl(),
                env.get(ENV_WEB_URL),
                saved != null ? saved.webUrl() : null,
                builtInDefaults.getProperty("web.url"),
                DEFAULT_WEB_URL
        );

        String deviceName = firstNonBlank(cli.deviceName(), defaultDeviceName());

        return new AgentConfig(
                trimTrailingSlash(serverUrl),
                trimTrailingSlash(webUrl),
                DEFAULT_POLL_INTERVAL_MS,
                DEFAULT_MAX_TEXT_BYTES,
                DEFAULT_MAX_IMAGE_BYTES,
                credentialsPath,
                cli.pairingCode(),
                cli.headless(),
                deviceName
        );
    }

    private static CliOverrides parseCliOverrides(String[] args) {
        String serverUrl = null;
        String webUrl = null;
        Path credentialsPath = null;
        String pairingCode = null;
        boolean headless = false;
        String deviceName = null;

        if (args != null) {
            for (String arg : args) {
                if (arg == null) {
                    continue;
                }
                if (arg.startsWith("--server=")) {
                    serverUrl = arg.substring("--server=".length()).trim();
                } else if (arg.startsWith("--web-url=")) {
                    webUrl = arg.substring("--web-url=".length()).trim();
                } else if (arg.startsWith("--pair=")) {
                    pairingCode = arg.substring("--pair=".length()).trim();
                } else if (arg.startsWith("--device-name=")) {
                    deviceName = arg.substring("--device-name=".length()).trim();
                } else if (arg.startsWith("--credentials=")) {
                    String path = arg.substring("--credentials=".length()).trim();
                    if (!path.isEmpty()) {
                        credentialsPath = Paths.get(path);
                    }
                } else if ("--headless".equals(arg)) {
                    headless = true;
                }
            }
        }
        return new CliOverrides(serverUrl, webUrl, credentialsPath, pairingCode, headless, deviceName);
    }

    private static Path defaultCredentialsPath() {
        return Paths.get(System.getProperty("user.home"), ".clipbridge", "credentials.json");
    }

    static String defaultDeviceName() {
        String os = System.getProperty("os.name", "Desktop");
        String lower = os.toLowerCase(Locale.ROOT);
        String label = lower.contains("win") ? "Windows"
                : (lower.contains("mac") ? "macOS" : "Linux");
        return "Desktop Agent (" + label + ")";
    }

    private static String firstNonBlank(String... candidates) {
        if (candidates == null) {
            return null;
        }
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate.trim();
            }
        }
        return null;
    }

    public static String trimTrailingSlash(String url) {
        if (url == null) {
            return null;
        }
        String trimmed = url.trim();
        while (trimmed.endsWith("/") && trimmed.length() > 1) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private record CliOverrides(
            String serverUrl,
            String webUrl,
            Path credentialsPath,
            String pairingCode,
            boolean headless,
            String deviceName
    ) {
    }
}
