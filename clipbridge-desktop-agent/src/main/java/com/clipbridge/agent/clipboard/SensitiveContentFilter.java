package com.clipbridge.agent.clipboard;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Local pre-upload filter that blocks OTPs, Luhn-valid payment cards, password tokens, and dev secrets.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class SensitiveContentFilter {

    private static final Pattern PRIVATE_KEY_PATTERN = Pattern.compile(
            "-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----"
    );

    private static final Pattern JWT_PATTERN = Pattern.compile(
            "\\beyJ[A-Za-z0-9_-]{8,}\\.eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\b"
    );

    private static final Pattern BEARER_HEADER_PATTERN = Pattern.compile(
            "(?i)\\bAuthorization:\\s*Bearer\\s+\\S{8,}"
    );

    private static final Pattern KNOWN_TOKEN_PATTERN = Pattern.compile(
            "\\b(?:AKIA[0-9A-Z]{16}|ASIA[0-9A-Z]{16}|ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|sk-[A-Za-z0-9_-]{16,}|AIza[0-9A-Za-z_-]{20,}|xox[baprs]-[A-Za-z0-9-]{10,})\\b"
    );

    private static final Pattern CREDENTIAL_URI_PATTERN = Pattern.compile(
            "(?i)\\b(?:https?|postgres(?:ql)?|mysql|redis|amqp|mongodb(?:\\+srv)?)://[^/\\s:@]+:[^/\\s@]+@"
    );

    private static final Pattern ENV_SECRET_PATTERN = Pattern.compile(
            "(?im)^(?:export\\s+)?[A-Z0-9_]*(?:PASSWORD|PASSWD|SECRET|API_KEY|ACCESS_KEY|TOKEN|PIN|CVV)[A-Z0-9_]*\\s*[:=]\\s*\\S+"
    );

    private static final Pattern OTP_OR_PIN_PATTERN = Pattern.compile("^\\d{4,8}$");

    private static final Pattern CARD_CANDIDATE_PATTERN = Pattern.compile("^[\\d\\s-]{13,25}$");

    private static final String PASSWORD_SYMBOLS = "!@#$%^&*+=?~:;<>[]{}()|/\\";

    public static Optional<String> detectSensitiveReason(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return Optional.empty();
        }
        String trimmed = rawText.trim();

        if (PRIVATE_KEY_PATTERN.matcher(trimmed).find()
                || JWT_PATTERN.matcher(trimmed).find()
                || BEARER_HEADER_PATTERN.matcher(trimmed).find()
                || KNOWN_TOKEN_PATTERN.matcher(trimmed).find()
                || CREDENTIAL_URI_PATTERN.matcher(trimmed).find()
                || ENV_SECRET_PATTERN.matcher(trimmed).find()) {
            return Optional.of("Private Key / Dev Secret");
        }

        if (trimmed.indexOf('\n') >= 0 || trimmed.indexOf('\r') >= 0) {
            return Optional.empty();
        }

        if (OTP_OR_PIN_PATTERN.matcher(trimmed).matches()) {
            return Optional.of("OTP / PIN");
        }

        if (isLuhnValidCard(trimmed)) {
            return Optional.of("Payment Card");
        }

        if (isPasswordLikeToken(trimmed)) {
            return Optional.of("Password-like Token");
        }

        return Optional.empty();
    }

    static boolean isLuhnValidCard(String singleLine) {
        if (!CARD_CANDIDATE_PATTERN.matcher(singleLine).matches()) {
            return false;
        }
        StringBuilder digits = new StringBuilder(19);
        for (int i = 0; i < singleLine.length(); i++) {
            char ch = singleLine.charAt(i);
            if (Character.isDigit(ch)) {
                digits.append(ch);
            }
        }
        int len = digits.length();
        if (len < 13 || len > 19) {
            return false;
        }
        boolean allZeros = true;
        for (int i = 0; i < len; i++) {
            if (digits.charAt(i) != '0') {
                allZeros = false;
                break;
            }
        }
        return !allZeros && passesLuhn(digits);
    }

    private static boolean passesLuhn(CharSequence digits) {
        int sum = 0;
        boolean doubleDigit = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (doubleDigit) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            doubleDigit = !doubleDigit;
        }
        return sum % 10 == 0;
    }

    private static boolean isPasswordLikeToken(String value) {
        int len = value.length();
        if (len < 8 || len > 48 || containsWhitespace(value)) {
            return false;
        }
        String lower = value.toLowerCase();
        if (lower.startsWith("http://")
                || lower.startsWith("https://")
                || lower.startsWith("ws://")
                || lower.startsWith("wss://")
                || lower.startsWith("ftp://")
                || lower.startsWith("~/")
                || value.startsWith("/")
                || (len >= 3 && Character.isLetter(value.charAt(0)) && value.charAt(1) == ':' && (value.charAt(2) == '\\' || value.charAt(2) == '/'))) {
            return false;
        }

        boolean hasLetter = false;
        boolean hasUpper = false;
        boolean hasLower = false;
        boolean hasDigit = false;
        boolean hasPasswordSymbol = false;

        for (int i = 0; i < len; i++) {
            char ch = value.charAt(i);
            if (Character.isLetter(ch)) {
                hasLetter = true;
                if (Character.isUpperCase(ch)) {
                    hasUpper = true;
                } else {
                    hasLower = true;
                }
            } else if (Character.isDigit(ch)) {
                hasDigit = true;
            } else if (PASSWORD_SYMBOLS.indexOf(ch) >= 0) {
                hasPasswordSymbol = true;
            }
        }

        // Catch typical everyday passwords (e.g. Bank@2026#, Hdfc$9912, MyP@ssword!)
        if (!hasLetter || !hasPasswordSymbol) {
            return false;
        }
        return hasDigit || (hasUpper && hasLower);
    }

    private static boolean containsWhitespace(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isWhitespace(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }
}
