package com.clipbridge.agent.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Optional;
import java.util.UUID;

/**
 * Persists device identity and JWT credentials locally so restarts keep the same paired device.
 */
@Slf4j
public class CredentialsStore {

    private final Path credentialsPath;
    private final ObjectMapper objectMapper;

    public CredentialsStore(Path credentialsPath) {
        this.credentialsPath = credentialsPath;
        this.objectMapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .enable(SerializationFeature.INDENT_OUTPUT);
    }

    public Optional<AgentCredentials> load() {
        if (!Files.exists(credentialsPath)) {
            return Optional.empty();
        }
        try {
            return Optional.of(objectMapper.readValue(credentialsPath.toFile(), AgentCredentials.class));
        } catch (IOException ex) {
            log.warn("Could not read credentials file {}: {}", credentialsPath, ex.getMessage());
            return Optional.empty();
        }
    }

    public void save(AgentCredentials credentials) throws IOException {
        Path parent = credentialsPath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        objectMapper.writeValue(credentialsPath.toFile(), credentials);
        restrictPermissions(credentialsPath);
    }

    public String ensureDeviceUuid(String serverUrl, String defaultDeviceName) throws IOException {
        Optional<AgentCredentials> existing = load();
        if (existing.isPresent() && existing.get().deviceUuid() != null && !existing.get().deviceUuid().isBlank()) {
            return existing.get().deviceUuid();
        }

        String generatedUuid = UUID.randomUUID().toString();
        AgentCredentials stub = new AgentCredentials(
                generatedUuid,
                null,
                defaultDeviceName,
                null,
                serverUrl,
                true,
                false
        );
        save(stub);
        return generatedUuid;
    }

    public void clearTokenPreservingDevice(String serverUrl, String fallbackDeviceName) throws IOException {
        Optional<AgentCredentials> existing = load();
        if (existing.isPresent()) {
            save(existing.get().withoutToken(serverUrl));
        } else {
            ensureDeviceUuid(serverUrl, fallbackDeviceName);
        }
    }

    private void restrictPermissions(Path path) {
        try {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException | IOException ignored) {
            // Non-POSIX filesystems (e.g. Windows NTFS) do not support POSIX mode bits
        }
    }
}
