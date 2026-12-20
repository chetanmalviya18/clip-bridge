package com.clipbridge.agent.pairing;

import com.clipbridge.agent.client.ApiClientException;
import com.clipbridge.agent.client.SyncApiClient;
import com.clipbridge.agent.client.dto.DeviceTokenResponse;
import com.clipbridge.agent.config.AgentCredentials;
import com.clipbridge.agent.config.CredentialsStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PairingServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void pairsValidCodeSavesCredentialsAndNormalizesUrls() {
        CredentialsStore store = new CredentialsStore(tempDir.resolve("credentials.json"));
        SyncApiClient apiClient = new SyncApiClient() {
            @Override
            public DeviceTokenResponse pairDevice(
                    String serverUrl,
                    String pairingCode,
                    String deviceName,
                    String deviceUuid
            ) {
                assertEquals("https://sync.example.com", serverUrl);
                assertEquals("654321", pairingCode);
                assertEquals("Work PC", deviceName);
                return new DeviceTokenResponse("issued-jwt", deviceUuid, 99L, "Work PC", "DESKTOP_AGENT");
            }
        };

        PairingService service = new PairingService(apiClient, store);
        PairingResult result = service.pair(
                "https://sync.example.com/",
                "https://app.example.com/",
                " 654321 ",
                "Work PC"
        );

        PairingResult.Success success = assertInstanceOf(PairingResult.Success.class, result);
        assertEquals("issued-jwt", success.credentials().deviceToken());
        assertEquals("https://sync.example.com", success.credentials().serverUrl());
        assertEquals("https://app.example.com", success.credentials().webUrl());

        Optional<AgentCredentials> loaded = store.load();
        assertTrue(loaded.isPresent());
        assertTrue(loaded.get().isPaired());
        assertEquals("issued-jwt", loaded.get().deviceToken());
        assertEquals("https://sync.example.com", loaded.get().serverUrl());
        assertEquals("https://app.example.com", loaded.get().webUrl());
    }

    @Test
    void rejectsMalformedCodeOrServerUrlBeforeNetworkCall() {
        CredentialsStore store = new CredentialsStore(tempDir.resolve("credentials.json"));
        SyncApiClient failingIfCalled = new SyncApiClient() {
            @Override
            public DeviceTokenResponse pairDevice(String s, String c, String d, String u) {
                throw new AssertionError("Should not invoke API when validation fails");
            }
        };
        PairingService service = new PairingService(failingIfCalled, store);

        PairingResult badCode = service.pair("http://localhost:8081", "http://localhost:5173", "12ab", "PC");
        PairingResult.Failure codeFailure = assertInstanceOf(PairingResult.Failure.class, badCode);
        assertTrue(codeFailure.message().contains("6-digit"));

        PairingResult badUrl = service.pair("ftp://invalid-host", "http://localhost:5173", "123456", "PC");
        PairingResult.Failure urlFailure = assertInstanceOf(PairingResult.Failure.class, badUrl);
        assertTrue(urlFailure.message().contains("http:// or https://"));
    }

    @Test
    void mapsWrongCodeAndNetworkFailuresToFriendlyMessages() {
        CredentialsStore store = new CredentialsStore(tempDir.resolve("credentials.json"));

        PairingService wrongCodeService = new PairingService(new SyncApiClient() {
            @Override
            public DeviceTokenResponse pairDevice(String s, String c, String d, String u) {
                throw new ApiClientException(400, "Invalid or expired pairing code");
            }
        }, store);
        PairingResult wrongCodeResult = wrongCodeService.pair(
                "http://localhost:8081", "http://localhost:5173", "111222", "PC"
        );
        String wrongMsg = assertInstanceOf(PairingResult.Failure.class, wrongCodeResult).message();
        assertTrue(wrongMsg.toLowerCase().contains("wrong or expired"));

        PairingService noNetworkService = new PairingService(new SyncApiClient() {
            @Override
            public DeviceTokenResponse pairDevice(String s, String c, String d, String u) throws IOException {
                throw new UnknownHostException("sync.example.com");
            }
        }, store);
        PairingResult noNetResult = noNetworkService.pair(
                "https://sync.example.com", "https://app.example.com", "111222", "PC"
        );
        String noNetMsg = assertInstanceOf(PairingResult.Failure.class, noNetResult).message();
        assertTrue(noNetMsg.toLowerCase().contains("network"));

        PairingService unreachableService = new PairingService(new SyncApiClient() {
            @Override
            public DeviceTokenResponse pairDevice(String s, String c, String d, String u) throws IOException {
                ConnectException connectEx = new ConnectException("Connection refused");
                connectEx.initCause(new java.nio.channels.ClosedChannelException());
                throw new IOException("Wrapped connect error", connectEx);
            }
        }, store);
        PairingResult unreachableResult = unreachableService.pair(
                "http://localhost:8081", "http://localhost:5173", "111222", "PC"
        );
        String unreachableMsg = assertInstanceOf(PairingResult.Failure.class, unreachableResult).message();
        assertTrue(unreachableMsg.toLowerCase().contains("unreachable"));
    }
}
