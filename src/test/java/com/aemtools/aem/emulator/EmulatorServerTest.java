package com.aemtools.aem.emulator;

import com.aemtools.aem.api.JcrApi;
import com.aemtools.aem.api.GuidesApi;
import com.aemtools.aem.api.QueryApi;
import com.aemtools.aem.api.ScreensApi;
import com.aemtools.aem.api.SitesApi;
import com.aemtools.aem.api.TranslationApi;
import com.aemtools.aem.client.AemApiClient;
import com.aemtools.aem.recipes.RecipeEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmulatorServerTest {
    @TempDir
    Path temp;
    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void realClientsShareContentAndSeeSubtreeChanges() throws Exception {
        try (var server = new EmulatorServer(0, null, null)) {
            AemApiClient client = new AemApiClient().withTarget(server.baseUrl(), null);
            try {
                assertEquals("ready", client.get("/_aem/health").path("status").asText());
                assertEquals("Demo", new SitesApi(client).listSites().getFirst().title());
                JcrApi jcr = new JcrApi(client);
                jcr.saveNode("/content/demo/jcr:content", Map.of("jcr:title", "New title"));
                jcr.copyNode("/content/demo", "/content/copy");
                jcr.moveNode("/content/copy", "/content/moved");
                assertThrows(IOException.class, () -> jcr.getNode("/content/copy", -1));
                assertEquals("New title", jcr.getNode("/content/moved", -1)
                    .path("jcr:content").path("jcr:title").asText());
                var hits = new QueryApi(client).search("/content", "cq:Page",
                    List.of("property=jcr:content/jcr:title", "property.value=New title", "p.offset=1"), 1);
                assertEquals(2, hits.path("total").asInt());
                assertFalse(hits.path("more").asBoolean());
                assertEquals(List.of("/content/moved"), QueryApi.hitPaths(hits));
                assertTrue(jcr.deleteNode("/content/moved"));
                assertThrows(IOException.class, () -> jcr.getNode("/content/moved/jcr:content", 0));
            } finally {
                client.close();
            }
        }
    }

    @Test
    void fixtureAndWritesSurviveRestartAndStateHasOneOwner() throws Exception {
        Path fixture = Path.of("examples/content-review-seed.json");
        Path state = temp.resolve("state");
        try (var server = new EmulatorServer(0, state, fixture)) {
            assertThrows(IOException.class, () -> new EmulatorServer(0, state, null));
            AemApiClient client = new AemApiClient().withTarget(server.baseUrl(), null);
            try {
                var preview = new RecipeEngine(client).contentReview("/content/review-demo", false);
                assertTrue(preview.success(), preview::error);
                assertTrue(preview.steps().contains("/content/review-demo/faq needs-title (preview)"));
                assertFalse(client.get("/content/review-demo/faq/jcr:content.json").has("reviewStatus"));
                var applied = new RecipeEngine(client).contentReview("/content/review-demo", true);
                assertTrue(applied.success(), applied::error);
                assertTrue(applied.steps().contains("Reviewed 2 pages, 1 with missing titles, 2 updated"));
            } finally {
                client.close();
            }
        }
        Path invalidSeed = Files.writeString(temp.resolve("invalid.json"), "not-json");
        try (var server = new EmulatorServer(0, state, invalidSeed)) {
            AemApiClient client = new AemApiClient().withTarget(server.baseUrl(), null);
            try {
                var rerun = new RecipeEngine(client).contentReview("/content/review-demo", true);
                assertTrue(rerun.success(), rerun::error);
                assertTrue(rerun.steps().contains("Reviewed 2 pages, 1 with missing titles, 0 updated"));
                assertEquals("ready", client.get("/content/review-demo/overview/jcr:content.json")
                    .path("reviewStatus").asText());
            } finally {
                client.close();
            }
        }
    }

    @Test
    void releasePreflightReportsMissingCopyThenPassesAfterFix() throws Exception {
        try (var server = new EmulatorServer(0, null, Path.of("examples/release-readiness-seed.json"));
             var client = new AemApiClient().withTarget(server.baseUrl(), null)) {
            String source = "/content/release-demo/en";
            String target = "/content/release-demo/fr";
            String map = "/content/dam/release-demo/handbook.ditamap";
            String location = "/content/screens/release-demo/locations/paris";
            assertEquals("aemsite", new GuidesApi(client).outputPresets(map).get(0).path("outputName").asText());
            assertEquals(1, ScreensApi.countDisplays(new ScreensApi(client).inventory(location)));
            assertEquals(List.of("/content/release-demo/es", "/content/release-demo/es/help"),
                new TranslationApi(client).readiness(source, "/content/release-demo/es").missingPages());
            RecipeEngine recipe = new RecipeEngine(client);
            var blocked = recipe.releaseReadiness(source, target, map, "aemsite", location);
            assertFalse(blocked.success());
            assertTrue(blocked.steps().contains("Missing language copy: " + target + "/help"));
            new JcrApi(client).saveNode(target + "/help", Map.of("jcr:primaryType", "cq:Page"));
            assertFalse(recipe.releaseReadiness(source, target, map, "missing-preset", location).success());
            var fixed = recipe.releaseReadiness(source, target, map, "aemsite", location);
            assertTrue(fixed.success(), fixed::error);
            assertTrue(fixed.steps().contains("Release preflight passed"));
        }
    }

    @Test
    void formWritesWorkAndInvalidRequestsLeaveTheSubtreeIntact() throws Exception {
        try (var server = new EmulatorServer(0, null, null)) {
            String url = server.baseUrl();
            assertEquals(201, send(request(url + "/content/demo/form")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("./labels=one&./labels=two")).build())
                .statusCode());
            assertEquals(409, send(request(url + "/content/demo")
                .header("X-Destination", "/content/demo/inside")
                .method("MOVE", HttpRequest.BodyPublishers.noBody()).build()).statusCode());
            assertEquals(400, send(request(url + "/bin/querybuilder.json?orderby=foo").build()).statusCode());
            assertEquals(403, send(request(url + "/content/demo/form")
                .header("Origin", "https://example.test").DELETE().build()).statusCode());
            assertEquals(404, send(request(url + "/api/unknown.json").build()).statusCode());
            var form = send(request(url + "/content/demo/form.json").build());
            assertEquals(200, form.statusCode());
            assertTrue(form.body().contains("\"labels\":[\"one\",\"two\"]"));
        }
    }

    private static HttpRequest.Builder request(String url) {
        return HttpRequest.newBuilder(URI.create(url));
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
