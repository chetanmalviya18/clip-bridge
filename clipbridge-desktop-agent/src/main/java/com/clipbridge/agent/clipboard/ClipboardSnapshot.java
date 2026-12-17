package com.clipbridge.agent.clipboard;

/**
 * Immutable snapshot read from the OS clipboard (either UTF-8 text or PNG-encoded screenshot bytes).
 */
public sealed interface ClipboardSnapshot permits ClipboardSnapshot.TextSnapshot, ClipboardSnapshot.ImageSnapshot {

    record TextSnapshot(String text, byte[] utf8Bytes) implements ClipboardSnapshot {
    }

    record ImageSnapshot(byte[] pngBytes) implements ClipboardSnapshot {
    }
}
