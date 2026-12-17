package com.clipbridge.agent.desktop;

import lombok.extern.slf4j.Slf4j;

import java.awt.Desktop;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.net.URI;
import java.util.Locale;
import java.util.Optional;

/**
 * Validates http/https URLs and opens them safely in the OS default browser.
 */
@Slf4j
public class BrowserOpener {

    @FunctionalInterface
    interface DesktopBrowseDelegate {
        boolean browse(URI uri) throws IOException;
    }

    private final DesktopBrowseDelegate delegate;

    public BrowserOpener() {
        this(uri -> {
            if (GraphicsEnvironment.isHeadless() || !Desktop.isDesktopSupported()) {
                return false;
            }
            Desktop desktop = Desktop.getDesktop();
            if (!desktop.isSupported(Desktop.Action.BROWSE)) {
                return false;
            }
            desktop.browse(uri);
            return true;
        });
    }

    BrowserOpener(DesktopBrowseDelegate delegate) {
        this.delegate = delegate;
    }

    public boolean openUrl(String rawUrl) {
        Optional<URI> safeUri = validateHttpUri(rawUrl);
        if (safeUri.isEmpty()) {
            log.warn("Blocked unsafe or invalid URL from browser open");
            return false;
        }
        try {
            return delegate.browse(safeUri.get());
        } catch (Exception ex) {
            log.warn("Failed to open URL in default browser: {}", ex.getMessage());
            return false;
        }
    }

    public static Optional<URI> validateHttpUri(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return Optional.empty();
        }
        try {
            URI uri = URI.create(rawUrl.trim());
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || host == null || host.isBlank()) {
                return Optional.empty();
            }
            String lowerScheme = scheme.toLowerCase(Locale.ROOT);
            if (!"http".equals(lowerScheme) && !"https".equals(lowerScheme)) {
                return Optional.empty();
            }
            return Optional.of(uri);
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }
}
