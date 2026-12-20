package com.clipbridge.agent.pairing;

import com.clipbridge.agent.config.AgentCredentials;

/**
 * Outcome of a device pairing attempt without throwing raw UI exceptions.
 */
public sealed interface PairingResult permits PairingResult.Success, PairingResult.Failure {

    record Success(AgentCredentials credentials) implements PairingResult {
    }

    record Failure(String message) implements PairingResult {
    }

    static PairingResult success(AgentCredentials credentials) {
        return new Success(credentials);
    }

    static PairingResult failure(String message) {
        return new Failure(message);
    }
}
