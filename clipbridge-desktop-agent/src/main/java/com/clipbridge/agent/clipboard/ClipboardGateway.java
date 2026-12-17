package com.clipbridge.agent.clipboard;

import java.util.Optional;

/**
 * Abstracts OS system clipboard reads and writes for safe handling and unit testing.
 */
public interface ClipboardGateway {

    Optional<ClipboardSnapshot> readCurrent();

    boolean writeText(String text);
}
