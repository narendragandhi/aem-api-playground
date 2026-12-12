package com.aemtools.aem;

import com.aemtools.aem.api.GuidesApi;
import com.aemtools.aem.client.AemApiClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GuidesApiContractTest {
    @Test
    void usesAdobeGuidesTranslationAndPublishingRoutes() throws Exception {
        record Request(String method, URI uri, String body) { }
        var requests = new LinkedBlockingQueue<Request>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                URI uri = exchange.getRequestURI();
                requests.add(new Request(exchange.getRequestMethod(), uri,
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                String response = switch (uri.getPath()) {
                    case "/bin/guides/v2/translation/project/create" ->
                        "{\"path\":\"/content/projects/demo\"}";
                    case "/bin/guides/v1/output/generate" ->
                        "{\"success\":true,\"generationId\":\"generation-1\"}";
                    default -> "{}";
                };
                byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try (var client = new AemApiClient().withTarget("http://127.0.0.1:" + server.getAddress().getPort(), null)) {
            var guides = new GuidesApi(client);
            var mapper = new ObjectMapper();
            String map = "/content/dam/help folder/handbook.ditamap";
            assertEquals("/content/projects/demo", guides.createTranslation(map, "Release", List.of("fr", "de"))
                .path("path").asText());
            var create = requests.remove();
            assertEquals("POST", create.method());
            assertEquals("/bin/guides/v2/translation/project/create", create.uri().getPath());
            assertEquals("de", mapper.readTree(create.body()).at("/translationDetailsList/0/languages/1").asText());
            guides.translationStatus("/content/projects/demo");
            assertEquals("/bin/guides/v1/translation/project/creationstatus?path=%2Fcontent%2Fprojects%2Fdemo",
                requests.remove().uri().toString());
            assertEquals("generation-1", guides.generateOutput(map, "aemsite").path("generationId").asText());
            var generate = requests.remove();
            assertEquals("POST", generate.method());
            assertEquals("/bin/guides/v1/output/generate", generate.uri().getPath());
            assertEquals(map, mapper.readTree(generate.body()).at("/map/path").asText());
            guides.outputStatus(map, "generation-1");
            assertEquals("/bin/guides/v1/output/status?mapPath=%2Fcontent%2Fdam%2Fhelp+folder%2Fhandbook.ditamap"
                + "&generationId=generation-1", requests.remove().uri().toString());
        } finally {
            server.stop(0);
        }
    }
}
