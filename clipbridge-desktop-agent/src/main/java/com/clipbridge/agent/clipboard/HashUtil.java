package com.clipbridge.agent.clipboard;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Computes lowercase SHA-256 hex digests for clipboard deduplication and anti-loop checks.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class HashUtil {

    private static final HexFormat HEX_FORMAT = HexFormat.of();

    public static String sha256Utf8(String value) {
        if (value == null) {
            return sha256Bytes(new byte[0]);
        }
        return sha256Bytes(value.getBytes(StandardCharsets.UTF_8));
    }

    public static String sha256Bytes(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HEX_FORMAT.formatHex(digest.digest(bytes != null ? bytes : new byte[0]));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }
}
