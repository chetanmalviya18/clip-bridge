package com.clipbridge.vault.enrichment;

import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;

/**
 * Abstraction for bounded Jsoup HTTP document fetching to keep URL enrichment unit-testable.
 */
public interface DocumentFetcher {

    int TIMEOUT_MS = 5000;
    int MAX_BODY_BYTES = 512 * 1024;
    String USER_AGENT = "ClipBridgeBot/1.0";

    Connection.Response fetch(URI uri) throws IOException;

    @Component
    class JsoupDocumentFetcher implements DocumentFetcher {

        @Override
        public Connection.Response fetch(URI uri) throws IOException {
            return Jsoup.connect(uri.toString())
                    .timeout(TIMEOUT_MS)
                    .maxBodySize(MAX_BODY_BYTES)
                    .followRedirects(false)
                    .userAgent(USER_AGENT)
                    .ignoreHttpErrors(false)
                    .execute();
        }
    }
}
