package com.clipbridge.agent.desktop;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrowserOpenerTest {

    @Test
    void opensValidHttpAndHttpsUrlsAndBlocksUnsafeSchemes() {
        List<URI> opened = new ArrayList<>();
        BrowserOpener opener = new BrowserOpener(uri -> {
            opened.add(uri);
            return true;
        });

        assertTrue(opener.openUrl("https://spring.io/projects/spring-boot"));
        assertTrue(opener.openUrl("http://localhost:5173"));
        assertFalse(opener.openUrl("file:///C:/Windows/System32/calc.exe"));
        assertFalse(opener.openUrl("javascript:alert(1)"));
        assertFalse(opener.openUrl("ftp://files.example.com/archive.zip"));
        assertFalse(opener.openUrl("   "));

        assertEquals(2, opened.size());
        assertEquals(URI.create("https://spring.io/projects/spring-boot"), opened.get(0));
        assertEquals(URI.create("http://localhost:5173"), opened.get(1));
    }
}
