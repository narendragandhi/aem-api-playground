package com.aemtools.aem;

import com.aemtools.aem.client.AemApiClient;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A write must never leave a stale cached GET behind (an MCP agent reads its own writes). */
class AemApiClientCacheTest {

    private HttpServer server;
    private final AtomicInteger version = new AtomicInteger();
    private AemApiClient client;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            if ("POST".equals(exchange.getRequestMethod())) {
                exchange.getRequestBody().readAllBytes();
                version.incrementAndGet();
            }
            byte[] body = ("{\"version\":" + version.get() + "}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        client = new AemApiClient().withTarget("http://127.0.0.1:" + server.getAddress().getPort(), "Basic eDp5");
        client.setCacheEnabled(true);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void repeatedGetIsServedFromCache() throws IOException {
        assertEquals(0, client.get("/x.json").path("version").asInt());
        version.set(5); // changed behind the client's back: a cached read is expected here
        assertEquals(0, client.get("/x.json").path("version").asInt());
    }

    @Test
    void formPostInvalidatesCachedGets() throws IOException {
        assertEquals(0, client.get("/x.json").path("version").asInt());
        client.postForm("/write", Map.of("a", "b"));
        assertEquals(1, client.get("/x.json").path("version").asInt());
    }

    @Test
    void configuredTtlIsHonoured() throws IOException {
        client.setCacheTtlMs(0);
        assertEquals(0, client.get("/x.json").path("version").asInt());
        version.set(7);
        assertEquals(7, client.get("/x.json").path("version").asInt());
    }
}
