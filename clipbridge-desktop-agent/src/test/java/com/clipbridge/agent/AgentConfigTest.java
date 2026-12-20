package com.clipbridge.agent;

import com.clipbridge.agent.config.AgentConfig;
import com.clipbridge.agent.config.AgentCredentials;
import com.clipbridge.agent.config.CredentialsStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentConfigTest {

    @TempDir
    Path tempDir;

    @Test
    void defaultsMatchHardwareAndProtocolLimits() {
        AgentConfig config = AgentConfig.defaults();

        assertEquals("http://localhost:8081", config.serverUrl());
        assertEquals("http://localhost:5173", config.webUrl());
        assertEquals(350L, config.pollIntervalMs());
        assertEquals(102_400, config.maxTextBytes());
        assertEquals(2_097_152, config.maxImageBytes());
        assertTrue(config.credentialsPath().toString().endsWith("credentials.json"));
        assertTrue(config.lockPath().toString().endsWith("agent.lock"));
    }

    @Test
    void parsesCliOverrideFlagsCleanly() {
        AgentConfig config = AgentConfig.fromArgs(new String[]{
                "--server=https://sync.example.com/",
                "--web-url=https://app.example.com/",
                "--pair=123456",
                "--device-name=Work Laptop",
                "--headless"
        });

        assertEquals("https://sync.example.com", config.serverUrl());
        assertEquals("https://app.example.com", config.webUrl());
        assertEquals("123456", config.pairingCode());
        assertEquals("Work Laptop", config.deviceName());
        assertTrue(config.headless());
    }

    @Test
    void enforcesUrlPrecedenceCliOverEnvOverSavedOverBuiltInDefaults() throws Exception {
        Properties builtIn = new Properties();
        builtIn.setProperty("server.url", "https://builtin.example.com/");
        builtIn.setProperty("web.url", "https://builtin-web.example.com/");

        AgentCredentials saved = new AgentCredentials(
                "dev-1", "tok-1", "Laptop", 1L,
                "https://saved.example.com/", true, false, "https://saved-web.example.com/"
        );

        Map<String, String> env = Map.of(
                AgentConfig.ENV_SERVER_URL, "https://env.example.com/",
                AgentConfig.ENV_WEB_URL, "https://env-web.example.com/"
        );

        // 1. Built-in properties win when CLI, env, and saved are empty
        AgentConfig fromBuiltIn = AgentConfig.fromArgs(new String[0], Map.of(), null, builtIn);
        assertEquals("https://builtin.example.com", fromBuiltIn.serverUrl());
        assertEquals("https://builtin-web.example.com", fromBuiltIn.webUrl());

        // 2. Saved credentials win over built-in defaults
        AgentConfig fromSaved = AgentConfig.fromArgs(new String[0], Map.of(), saved, builtIn);
        assertEquals("https://saved.example.com", fromSaved.serverUrl());
        assertEquals("https://saved-web.example.com", fromSaved.webUrl());

        // 3. Env vars win over saved credentials and built-in defaults
        AgentConfig fromEnv = AgentConfig.fromArgs(new String[0], env, saved, builtIn);
        assertEquals("https://env.example.com", fromEnv.serverUrl());
        assertEquals("https://env-web.example.com", fromEnv.webUrl());

        // 4. CLI flags win over everything else
        AgentConfig fromCli = AgentConfig.fromArgs(
                new String[]{"--server=https://cli.example.com/", "--web-url=https://cli-web.example.com/"},
                env, saved, builtIn
        );
        assertEquals("https://cli.example.com", fromCli.serverUrl());
        assertEquals("https://cli-web.example.com", fromCli.webUrl());

        // 5. Real credentials file is loaded automatically when --credentials is passed
        Path credsFile = tempDir.resolve("credentials.json");
        new CredentialsStore(credsFile).save(saved);
        AgentConfig loadedFromDisk = AgentConfig.fromArgs(new String[]{"--credentials=" + credsFile});
        assertEquals("https://saved.example.com", loadedFromDisk.serverUrl());
        assertEquals("https://saved-web.example.com", loadedFromDisk.webUrl());
    }
}
