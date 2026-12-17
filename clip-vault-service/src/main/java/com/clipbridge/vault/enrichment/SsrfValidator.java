package com.clipbridge.vault.enrichment;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;

/**
 * Validates external URLs and DNS resolution results to block SSRF access to internal networks.
 */
@Component
public class SsrfValidator {

    @FunctionalInterface
    interface HostResolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    private final HostResolver hostResolver;

    @Autowired
    public SsrfValidator() {
        this(InetAddress::getAllByName);
    }

    SsrfValidator(HostResolver hostResolver) {
        this.hostResolver = hostResolver;
    }

    public URI validate(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("URL is blank");
        }
        URI uri;
        try {
            uri = URI.create(rawUrl.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid URL syntax", ex);
        }
        return validate(uri);
    }

    public URI validate(URI uri) {
        if (uri == null || uri.getScheme() == null) {
            throw new IllegalArgumentException("URL scheme is required");
        }

        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new IllegalArgumentException("Unsupported URL scheme: " + scheme);
        }

        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("URL host is required");
        }

        String normalizedHost = host.toLowerCase(Locale.ROOT);
        if ("localhost".equals(normalizedHost)
                || normalizedHost.endsWith(".localhost")
                || normalizedHost.endsWith(".local")
                || normalizedHost.endsWith(".internal")) {
            throw new IllegalArgumentException("Internal host is blocked: " + host);
        }

        InetAddress[] addresses;
        try {
            addresses = hostResolver.resolve(host);
        } catch (UnknownHostException ex) {
            throw new IllegalArgumentException("Host could not be resolved: " + host, ex);
        }

        if (addresses == null || addresses.length == 0) {
            throw new IllegalArgumentException("No DNS addresses returned for host: " + host);
        }

        for (InetAddress address : addresses) {
            if (isBlockedAddress(address)) {
                throw new IllegalArgumentException("Resolved IP address is blocked for SSRF protection: " + host);
            }
        }
        return uri;
    }

    private boolean isBlockedAddress(InetAddress address) {
        if (address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }

        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int first = Byte.toUnsignedInt(bytes[0]);
            int second = Byte.toUnsignedInt(bytes[1]);
            // Block 0.0.0.0/8 ("this network") and 100.64.0.0/10 (carrier-grade NAT)
            if (first == 0 || (first == 100 && second >= 64 && second <= 127)) {
                return true;
            }
        } else if (bytes.length == 16) {
            int first = Byte.toUnsignedInt(bytes[0]);
            // Block IPv6 unique local addresses (fc00::/7)
            if ((first & 0xfe) == 0xfc) {
                return true;
            }
        }
        return false;
    }
}
