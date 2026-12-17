package com.clipbridge.agent.clipboard;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SensitiveContentFilterTest {

    @Test
    void blocksOtpsAndLuhnValidPaymentCards() {
        assertEquals("OTP / PIN", SensitiveContentFilter.detectSensitiveReason("482910").orElseThrow());
        assertEquals("OTP / PIN", SensitiveContentFilter.detectSensitiveReason("1234").orElseThrow());
        assertEquals("Payment Card", SensitiveContentFilter.detectSensitiveReason("4111 1111 1111 1111").orElseThrow());
        assertEquals("Payment Card", SensitiveContentFilter.detectSensitiveReason("5500-0000-0000-0004").orElseThrow());
    }

    @Test
    void blocksEverydayPasswordsAndDeveloperSecrets() {
        assertEquals("Password-like Token", SensitiveContentFilter.detectSensitiveReason("Bank@2026#").orElseThrow());
        assertEquals("Password-like Token", SensitiveContentFilter.detectSensitiveReason("Hdfc$9912").orElseThrow());
        assertEquals("Private Key / Dev Secret", SensitiveContentFilter.detectSensitiveReason(
                "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0THsR8U"
        ).orElseThrow());
        assertEquals("Private Key / Dev Secret", SensitiveContentFilter.detectSensitiveReason(
                "-----BEGIN RSA PRIVATE KEY-----\nMIIEowIBAAKCAQE...\n-----END RSA PRIVATE KEY-----"
        ).orElseThrow());
        assertEquals("Private Key / Dev Secret", SensitiveContentFilter.detectSensitiveReason(
                "DB_PASSWORD=supersecret"
        ).orElseThrow());
        assertEquals("Private Key / Dev Secret", SensitiveContentFilter.detectSensitiveReason(
                "postgresql://admin:pass123@localhost:5433/clipbridge"
        ).orElseThrow());
    }

    @Test
    void allowsNormalUrlsCliCommandsCodeIdentifiersAndProse() {
        assertTrue(SensitiveContentFilter.detectSensitiveReason("https://www.linkedin.com/jobs/view/4123456789").isEmpty());
        assertTrue(SensitiveContentFilter.detectSensitiveReason("mvn spring-boot:run -Dspring-boot.run.jvmArguments=\"-Xmx256m\"").isEmpty());
        assertTrue(SensitiveContentFilter.detectSensitiveReason("docker compose up -d").isEmpty());
        assertTrue(SensitiveContentFilter.detectSensitiveReason("ClipVaultService").isEmpty());
        assertTrue(SensitiveContentFilter.detectSensitiveReason("device-sync-service").isEmpty());
        assertTrue(SensitiveContentFilter.detectSensitiveReason("Remember to apply to Acme Corp before 5pm").isEmpty());
    }
}
