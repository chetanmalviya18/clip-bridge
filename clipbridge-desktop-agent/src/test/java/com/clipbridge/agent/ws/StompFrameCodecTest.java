package com.clipbridge.agent.ws;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StompFrameCodecTest {

    @Test
    void encodesStompConnectSubscribeSendAndDisconnect() {
        String connect = StompFrameCodec.encodeConnect("localhost", "jwt-abc", 20_000L);
        assertTrue(connect.startsWith("CONNECT\n"));
        assertTrue(connect.contains("accept-version:1.2\n"));
        assertTrue(connect.contains("Authorization:Bearer jwt-abc\n"));
        assertTrue(connect.endsWith("\0"));

        String subscribe = StompFrameCodec.encodeSubscribe("sub-1", "/user/queue/clips");
        assertTrue(subscribe.contains("destination:/user/queue/clips\n"));

        String heartbeat = StompFrameCodec.encodeSendJson("/app/device.heartbeat", "{}");
        assertTrue(heartbeat.contains("content-length:2\n"));
        assertTrue(heartbeat.endsWith("\n\n{}\0"));

        assertEquals("DISCONNECT\n\n\0", StompFrameCodec.encodeDisconnect());
    }

    @Test
    void drainsChunkedFramesIgnoresHeartbeatsAndUnescapesColons() {
        StringBuilder stream = new StringBuilder("\n\nCONNECTED\nversion:1.2\nserver\\cname:clipbridge\\c8081\n\n\0");
        stream.append("MESSAGE\ndestination:/user/queue/clips\n\n{\"rawContent\":\"hi");

        List<StompFrameCodec.StompFrame> firstBatch = StompFrameCodec.drainFrames(stream);
        assertEquals(1, firstBatch.size());
        assertEquals("CONNECTED", firstBatch.get(0).command());
        assertEquals("clipbridge:8081", firstBatch.get(0).headers().get("server:name"));

        stream.append("\"}\0");
        List<StompFrameCodec.StompFrame> secondBatch = StompFrameCodec.drainFrames(stream);
        assertEquals(1, secondBatch.size());
        assertEquals("MESSAGE", secondBatch.get(0).command());
        assertEquals("/user/queue/clips", secondBatch.get(0).headers().get("destination"));
        assertEquals("{\"rawContent\":\"hi\"}", secondBatch.get(0).body());
        assertEquals(0, stream.length());
    }

    @Test
    void convertsHttpAndHttpsServerUrlsToWebSocketUris() {
        assertEquals(URI.create("ws://localhost:8081/ws-clip"), StompWebSocketClient.toWebSocketUri("http://localhost:8081"));
        assertEquals(URI.create("ws://api.example.com:8080/ws-clip"), StompWebSocketClient.toWebSocketUri("http://api.example.com:8080"));
        assertEquals(URI.create("wss://sync.clipbridge.dev/ws-clip"), StompWebSocketClient.toWebSocketUri("https://sync.clipbridge.dev"));
        assertEquals(URI.create("wss://api.example.com/ws-clip"), StompWebSocketClient.toWebSocketUri("https://api.example.com"));
        assertEquals(URI.create("wss://api.example.com:8443/ws-clip"), StompWebSocketClient.toWebSocketUri("https://api.example.com:8443"));
    }
}
