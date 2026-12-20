package com.clipbridge.agent.config;

import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;

/**
 * OS-level file lock in ~/.clipbridge so duplicate launches exit quietly without double-syncing.
 */
@Slf4j
public final class SingleInstanceLock implements AutoCloseable {

    private final Path lockPath;
    private final FileChannel channel;
    private final FileLock lock;

    private SingleInstanceLock(Path lockPath, FileChannel channel, FileLock lock) {
        this.lockPath = lockPath;
        this.channel = channel;
        this.lock = lock;
    }

    public static Optional<SingleInstanceLock> tryAcquire(Path lockPath) {
        if (lockPath == null) {
            return Optional.empty();
        }
        FileChannel channel = null;
        try {
            Path parent = lockPath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            channel = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            FileLock lock;
            try {
                lock = channel.tryLock();
            } catch (OverlappingFileLockException ex) {
                closeQuietly(channel);
                return Optional.empty();
            }
            if (lock == null) {
                closeQuietly(channel);
                return Optional.empty();
            }
            writePidQuietly(channel);
            return Optional.of(new SingleInstanceLock(lockPath, channel, lock));
        } catch (IOException ex) {
            closeQuietly(channel);
            log.warn("Could not acquire single-instance lock at {}: {}", lockPath, ex.getMessage());
            return Optional.empty();
        }
    }

    public Path lockPath() {
        return lockPath;
    }

    @Override
    public void close() {
        try {
            if (lock != null && lock.isValid()) {
                lock.release();
            }
        } catch (IOException ex) {
            log.debug("Ignoring error while releasing lock {}: {}", lockPath, ex.getMessage());
        } finally {
            closeQuietly(channel);
        }
    }

    private static void writePidQuietly(FileChannel channel) {
        try {
            channel.truncate(0);
            byte[] pidBytes = (ProcessHandle.current().pid() + System.lineSeparator())
                    .getBytes(StandardCharsets.UTF_8);
            channel.write(ByteBuffer.wrap(pidBytes));
            channel.force(false);
        } catch (IOException ignored) {
            // PID metadata is informational only; OS FileLock already protects single-instance ownership.
        }
    }

    private static void closeQuietly(FileChannel channel) {
        if (channel == null) {
            return;
        }
        try {
            channel.close();
        } catch (IOException ignored) {
            // Ignore close cleanup error
        }
    }
}
