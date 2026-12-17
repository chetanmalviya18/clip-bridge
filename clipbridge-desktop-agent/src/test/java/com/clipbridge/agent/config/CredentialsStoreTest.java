package com.clipbridge.agent.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CredentialsStoreTest {

    @TempDir
    Path tempDir;

    @Test
    void generatesPersistentDeviceUuidAndRoundtripsCredentials() throws Exception {
        Path credsFile = tempDir.resolve(".clipbridge").resolve("credentials.json");
        CredentialsStore store = new CredentialsStore(credsFile);

        String uuidFirst = store.ensureDeviceUuid("http://localhost:8081", "Desktop Agent (Windows)");
        String uuidSecond = store.ensureDeviceUuid("http://localhost:8081", "Desktop Agent (Windows)");

        assertNotNull(uuidFirst);
        assertEquals(uuidFirst, uuidSecond);

        AgentCredentials paired = new AgentCredentials(
                uuidFirst, "jwt-token-value", "My Laptop", 42L,
                "http://localhost:8081", true, false
        );
        store.save(paired);

        Optional<AgentCredentials> loaded = store.load();
        assertTrue(loaded.isPresent());
        assertTrue(loaded.get().isPaired());
        assertEquals("jwt-token-value", loaded.get().deviceToken());
        assertEquals(42L, loaded.get().userId());

        store.clearTokenPreservingDevice("http://localhost:8081", "My Laptop");
        Optional<AgentCredentials> afterClear = store.load();
        assertTrue(afterClear.isPresent());
        assertFalse(afterClear.get().isPaired());
        assertEquals(uuidFirst, afterClear.get().deviceUuid());
    }
}
