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
}
