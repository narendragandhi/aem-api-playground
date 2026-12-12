package com.aemtools.aem.api;

import com.aemtools.aem.client.AemApiClient;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.stream.StreamSupport;

public class ScreensApi {
    public static final String ENDPOINT = "/api/screens";
    private final AemApiClient client;

    public ScreensApi(AemApiClient client) {
        this.client = client;
    }

    public static String resourcePath(String path) {
        if (path.equals("/content/screens")) {
            return ENDPOINT + ".json";
        }
        return ENDPOINT + ContentPath.encodedBelow(path, "/content/screens") + ".json";
    }

    public JsonNode inventory(String path) throws IOException {
        JsonNode resource = client.get(resourcePath(path));
        if (!resource.path("class").isArray()) {
            throw new IOException("Expected an AEM Screens Siren resource");
        }
        return resource;
    }

    public static long countDisplays(JsonNode location) {
        return StreamSupport.stream(location.path("entities").spliterator(), false)
            .filter(entity -> StreamSupport.stream(entity.path("class").spliterator(), false)
                .anyMatch(type -> "aem-io/screens/display".equals(type.asText())))
            .count();
    }
}
