package com.clipbridge.vault.enrichment;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.URI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SsrfValidatorTest {

    @Test
    void allowsPublicHttpAndHttpsUrls() {
        SsrfValidator validator = new SsrfValidator(host -> new InetAddress[]{
                InetAddress.getByAddress(host, new byte[]{93, (byte) 184, (byte) 216, 34})
        });

        URI uri = validator.validate("https://example.com/jobs/123");
        assertEquals("example.com", uri.getHost());
    }

    @Test
    void rejectsNonHttpSchemesAndInternalHostnames() {
        SsrfValidator validator = new SsrfValidator(host -> new InetAddress[]{
                InetAddress.getByAddress(host, new byte[]{93, (byte) 184, (byte) 216, 34})
        });

        assertThrows(IllegalArgumentException.class, () -> validator.validate("ftp://example.com/file"));
        assertThrows(IllegalArgumentException.class, () -> validator.validate("file:///etc/passwd"));
        assertThrows(IllegalArgumentException.class, () -> validator.validate("http://localhost:8081/actuator"));
        assertThrows(IllegalArgumentException.class, () -> validator.validate("http://postgres.internal:5432"));
        assertThrows(IllegalArgumentException.class, () -> validator.validate("http://printer.local/status"));
    }

    @Test
    void rejectsPrivateLoopbackAndMetadataIps() {
        SsrfValidator validator = new SsrfValidator(host -> switch (host) {
            case "loop.example" -> new InetAddress[]{InetAddress.getByAddress(host, new byte[]{127, 0, 0, 1})};
            case "priv10.example" -> new InetAddress[]{InetAddress.getByAddress(host, new byte[]{10, 0, 0, 5})};
            case "priv192.example" -> new InetAddress[]{InetAddress.getByAddress(host, new byte[]{(byte) 192, (byte) 168, 1, 10})};
            case "meta.example" -> new InetAddress[]{InetAddress.getByAddress(host, new byte[]{(byte) 169, (byte) 254, (byte) 169, (byte) 254})};
            default -> new InetAddress[]{InetAddress.getByAddress(host, new byte[]{0, 0, 0, 0})};
        });

        assertThrows(IllegalArgumentException.class, () -> validator.validate("http://loop.example:8081"));
        assertThrows(IllegalArgumentException.class, () -> validator.validate("http://priv10.example"));
        assertThrows(IllegalArgumentException.class, () -> validator.validate("http://priv192.example"));
        assertThrows(IllegalArgumentException.class, () -> validator.validate("http://meta.example/latest/meta-data"));
        assertThrows(IllegalArgumentException.class, () -> validator.validate("http://zero.example"));
    }
}
