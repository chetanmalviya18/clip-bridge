package com.clipbridge.agent;

import com.clipbridge.agent.config.AgentConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentConfigTest {

    @Test
    void defaultsMatchHardwareAndProtocolLimits() {
        AgentConfig config = AgentConfig.defaults();

        assertEquals("http://localhost:8081", config.serverUrl());
        assertEquals(350L, config.pollIntervalMs());
        assertEquals(102_400, config.maxTextBytes());
        assertEquals(2_097_152, config.maxImageBytes());
        assertTrue(config.credentialsPath().toString().endsWith("credentials.json"));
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
}
