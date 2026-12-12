package com.aemtools.aem.api;

import com.aemtools.aem.client.AemApiClient;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Compares Sites language-copy page paths using Sling and Query Builder. */
public class TranslationApi {
    private final AemApiClient client;

    public record Readiness(String source, String target, int sourcePages, List<String> missingPages) {
        public boolean ready() {
            return missingPages.isEmpty();
        }
    }

    public TranslationApi(AemApiClient client) {
        this.client = client;
    }

    public Readiness readiness(String source, String target) throws IOException {
        String sourceUrl = ContentPath.encodedBelow(source, "/content");
        String targetUrl = ContentPath.encodedBelow(target, "/content");
        if (source.equals(target) || source.startsWith(target + "/") || target.startsWith(source + "/")) {
            throw new IllegalArgumentException("Source and target must be separate language roots");
        }
        if (!isPage(new JcrApi(client).getNode(sourceUrl, 0))) {
            throw new IOException("Source language root must be a cq:Page");
        }
        Set<String> sourcePages = new TreeSet<>(descendants(source));
        sourcePages.add(source);
        Set<String> targetPages = new HashSet<>();
        try {
            if (!isPage(new JcrApi(client).getNode(targetUrl, 0))) {
                throw new IOException("Target language root must be a cq:Page");
            }
            targetPages.add(target);
            targetPages.addAll(descendants(target));
        } catch (AemApiClient.HttpStatusException e) {
            if (e.statusCode() != 404 || targetPages.contains(target)) {
                throw e;
            }
        }
        List<String> missing = sourcePages.stream().map(page -> target + page.substring(source.length()))
            .filter(page -> !targetPages.contains(page)).toList();
        return new Readiness(source, target, sourcePages.size(), missing);
    }

    private List<String> descendants(String root) throws IOException {
        JsonNode response = new QueryApi(client).search(root, "cq:Page", List.of(), 0);
        if (!response.path("success").asBoolean() || !response.path("hits").isArray()
            || response.path("more").asBoolean()) {
            throw new IOException("Query Builder did not return a complete page list for " + root);
        }
        List<String> paths = QueryApi.hitPaths(response);
        if (paths.size() != response.path("hits").size()
            || paths.stream().anyMatch(path -> !path.equals(root) && !path.startsWith(root + "/"))) {
            throw new IOException("Query Builder returned unexpected page paths for " + root);
        }
        return paths;
    }

    private static boolean isPage(JsonNode node) {
        return "cq:Page".equals(node.path("jcr:primaryType").asText());
    }
}
