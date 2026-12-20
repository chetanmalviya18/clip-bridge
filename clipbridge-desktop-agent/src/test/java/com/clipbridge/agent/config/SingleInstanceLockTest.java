package com.clipbridge.agent.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SingleInstanceLockTest {

    @TempDir
    Path tempDir;

    @Test
    void preventsDuplicateInstanceUntilFirstReleasesLock() {
        Path lockFile = tempDir.resolve(".clipbridge").resolve("agent.lock");

        Optional<SingleInstanceLock> first = SingleInstanceLock.tryAcquire(lockFile);
        assertTrue(first.isPresent());
        assertTrue(Files.exists(lockFile));

        try (SingleInstanceLock heldLock = first.get()) {
            Optional<SingleInstanceLock> second = SingleInstanceLock.tryAcquire(lockFile);
            assertFalse(second.isPresent(), "Duplicate instance must not acquire lock while held");
        }

        Optional<SingleInstanceLock> reacquired = SingleInstanceLock.tryAcquire(lockFile);
        assertTrue(reacquired.isPresent(), "Lock must be acquirable again after release");
        reacquired.get().close();
    }
}
