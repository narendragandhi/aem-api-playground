package com.aemtools.aem.api;

import com.aemtools.aem.client.AemApiClient;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

public class GuidesApi {
    public static final String OUTPUT_ENDPOINT = "/bin/publishlistener";
    private final AemApiClient client;

    public GuidesApi(AemApiClient client) {
        this.client = client;
    }

    public JsonNode outputPresets(String map) throws IOException {
        validateMap(map);
        var response = client.postForm(OUTPUT_ENDPOINT, Map.of(":operation", "getalloutputs", "sourcePath", map));
        JsonNode presets = client.getObjectMapper().readTree(response.body());
        if (presets == null || !presets.isArray()) {
            throw new IOException("Expected a Guides output preset array");
        }
        return presets;
    }

    public JsonNode createTranslation(String map, String title, List<String> languages) throws IOException {
        validateMap(map);
        if (title.isBlank() || languages.isEmpty() || languages.stream().anyMatch(String::isBlank)) {
            throw new IllegalArgumentException("A title and at least one language are required");
        }
        var details = Map.of("map", Map.of("path", map), "languages", languages,
            "versionDetails", Map.of("versionSelector", "latestVersion"));
        JsonNode response = client.post("/bin/guides/v2/translation/project/create",
            Map.of("title", title, "type", "newTranslationProject", "translationDetailsList", List.of(details)));
        if (response.path("path").asText("").isBlank()) {
            throw new IOException("Guides did not return a translation project path");
        }
        return response;
    }

    public JsonNode translationStatus(String projectPath) throws IOException {
        ContentPath.encodedBelow(projectPath, "/content/projects");
        return client.get("/bin/guides/v1/translation/project/creationstatus?path=" + query(projectPath));
    }

    public JsonNode generateOutput(String map, String presetId) throws IOException {
        validateMap(map);
        JsonNode response = client.post("/bin/guides/v1/output/generate",
            Map.of("map", Map.of("path", map), "presetId", presetId));
        if (!response.path("success").asBoolean() || response.path("generationId").asText("").isBlank()) {
            throw new IOException("Guides did not return a successful generation ID");
        }
        return response;
    }

    public JsonNode outputStatus(String map, String generationId) throws IOException {
        validateMap(map);
        return client.get("/bin/guides/v1/output/status?mapPath=" + query(map)
            + "&generationId=" + query(generationId));
    }

    private static void validateMap(String map) {
        ContentPath.encodedBelow(map, "/content/dam");
        if (!map.endsWith(".ditamap")) {
            throw new IllegalArgumentException("Expected a .ditamap document");
        }
    }

    private static String query(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
