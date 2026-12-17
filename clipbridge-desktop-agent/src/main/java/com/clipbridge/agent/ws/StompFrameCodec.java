package com.clipbridge.agent.ws;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal STOMP 1.2 frame encoder and stream decoder (CONNECT, SUBSCRIBE, SEND, DISCONNECT).
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class StompFrameCodec {

    public record StompFrame(String command, Map<String, String> headers, String body) {
    }

    public static String encodeConnect(String host, String bearerToken, long heartbeatSendMs) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("accept-version", "1.2");
        headers.put("host", host != null && !host.isBlank() ? host : "localhost");
        headers.put("heart-beat", heartbeatSendMs + ",0");
        headers.put("Authorization", "Bearer " + bearerToken);
        return encodeFrame("CONNECT", headers, "");
    }

    public static String encodeSubscribe(String id, String destination) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("id", id);
        headers.put("destination", destination);
        headers.put("ack", "auto");
        return encodeFrame("SUBSCRIBE", headers, "");
    }

    public static String encodeSendJson(String destination, String jsonBody) {
        String body = jsonBody != null ? jsonBody : "";
        int byteLen = body.getBytes(StandardCharsets.UTF_8).length;
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("destination", destination);
        headers.put("content-type", "application/json");
        headers.put("content-length", String.valueOf(byteLen));
        return encodeFrame("SEND", headers, body);
    }

    public static String encodeDisconnect() {
        return encodeFrame("DISCONNECT", Map.of(), "");
    }

    public static String encodeFrame(String command, Map<String, String> headers, String body) {
        StringBuilder sb = new StringBuilder();
        sb.append(command).append('\n');
        if (headers != null) {
            headers.forEach((k, v) -> sb.append(escapeHeader(k)).append(':').append(escapeHeader(v)).append('\n'));
        }
        sb.append('\n');
        if (body != null && !body.isEmpty()) {
            sb.append(body);
        }
        sb.append('\0');
        return sb.toString();
    }

    /**
     * Extracts all complete NULL-terminated frames from buffer, preserving incomplete trailing bytes.
     */
    public static List<StompFrame> drainFrames(StringBuilder buffer) {
        List<StompFrame> frames = new ArrayList<>();
        while (true) {
            stripLeadingHeartbeats(buffer);
            int nulIndex = buffer.indexOf("\0");
            if (nulIndex < 0) {
                break;
            }
            String rawFrame = buffer.substring(0, nulIndex);
            buffer.delete(0, nulIndex + 1);
            StompFrame parsed = parseSingleFrame(rawFrame);
            if (parsed != null) {
                frames.add(parsed);
            }
        }
        return frames;
    }

    private static void stripLeadingHeartbeats(StringBuilder buffer) {
        int idx = 0;
        while (idx < buffer.length()) {
            char ch = buffer.charAt(idx);
            if (ch == '\n' || ch == '\r') {
                idx++;
            } else {
                break;
            }
        }
        if (idx > 0) {
            buffer.delete(0, idx);
        }
    }

    private static StompFrame parseSingleFrame(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.replace("\r\n", "\n");
        int headerEnd = normalized.indexOf("\n\n");
        String headerSection = headerEnd >= 0 ? normalized.substring(0, headerEnd) : normalized;
        String body = headerEnd >= 0 ? normalized.substring(headerEnd + 2) : "";

        String[] lines = headerSection.split("\n", -1);
        if (lines.length == 0 || lines[0].isBlank()) {
            return null;
        }

        String command = lines[0].trim();
        Map<String, String> headers = new LinkedHashMap<>();
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            int colon = line.indexOf(':');
            if (colon > 0) {
                String key = unescapeHeader(line.substring(0, colon));
                String value = unescapeHeader(line.substring(colon + 1));
                headers.putIfAbsent(key, value);
            }
        }
        return new StompFrame(command, headers, body);
    }

    private static String escapeHeader(String value) {
        if (value == null) {
            return "";
        }
        return value
                .replace("\\", "\\\\")
                .replace("\r", "\\r")
                .replace("\n", "\\n")
                .replace(":", "\\c");
    }

    private static String unescapeHeader(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '\\' && i + 1 < value.length()) {
                char next = value.charAt(++i);
                switch (next) {
                    case 'r' -> out.append('\r');
                    case 'n' -> out.append('\n');
                    case 'c' -> out.append(':');
                    case '\\' -> out.append('\\');
                    default -> out.append('\\').append(next);
                }
            } else {
                out.append(ch);
            }
        }
        return out.toString();
    }
}
