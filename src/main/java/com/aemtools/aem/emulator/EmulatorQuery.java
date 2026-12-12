package com.aemtools.aem.emulator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class EmulatorQuery {
    private static final Set<String> SUPPORTED = Set.of("path", "type", "property", "property.value",
        "fulltext", "p.limit", "p.offset", "p.hits", "p.guessTotal");

    private EmulatorQuery() {
    }

    static ObjectNode search(ContentStore store, Map<String, String> params, ObjectMapper mapper) {
        if (!SUPPORTED.containsAll(params.keySet())) {
            throw new RequestException(400, "Unsupported Query Builder parameter");
        }
        String root = params.getOrDefault("path", "/content");
        if (!ContentStore.validPath(root)) {
            throw new RequestException(400, "Query path must be under /content");
        }
        int limit = number(params.getOrDefault("p.limit", "10"), "p.limit");
        int offset = number(params.getOrDefault("p.offset", "0"), "p.offset");
        if (offset < 0 || limit < -1) {
            throw new RequestException(400, "Invalid Query Builder pagination");
        }
        String hitMode = params.getOrDefault("p.hits", "simple");
        if (!Set.of("simple", "full").contains(hitMode)) {
            throw new RequestException(400, "Supported p.hits values are simple and full");
        }
        String type = params.getOrDefault("type", "");
        String property = params.get("property");
        String value = params.get("property.value");
        if (property == null && value != null || property != null && property.isBlank()) {
            throw new RequestException(400, "property.value requires a property name");
        }
        String fulltext = params.getOrDefault("fulltext", "").toLowerCase(Locale.ROOT);
        List<String> matches = store.descendants(root)
            .filter(path -> type.isEmpty() || type.equals(store.get(path).path("jcr:primaryType").asText()))
            .filter(path -> property == null || propertyMatches(store, path, property, value))
            .filter(path -> fulltext.isEmpty() || containsText(store.get(path), fulltext)
                || containsText(store.get(path + "/jcr:content"), fulltext))
            .toList();
        ObjectNode response = mapper.createObjectNode().put("success", true).put("total", matches.size())
            .put("offset", offset);
        var hits = response.putArray("hits");
        int start = Math.min(offset, matches.size());
        int count = limit <= 0 ? matches.size() - start : Math.min(limit, matches.size() - start);
        for (String path : matches.subList(start, start + count)) {
            if (hitMode.equals("full")) {
                hits.add(store.render(path, 1).put("jcr:path", path));
            } else {
                ObjectNode hit = hits.addObject().put("path", path).put("name", ContentStore.name(path));
                JsonNode content = store.get(path + "/jcr:content");
                JsonNode properties = content != null ? content : store.get(path);
                hit.put("title", properties.path("jcr:title").asText(ContentStore.name(path)));
            }
        }
        return response.put("results", count).put("more", start + count < matches.size());
    }

    static int number(String raw, String parameter) {
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw new RequestException(400, "Expected an integer for " + parameter);
        }
    }

    private static boolean propertyMatches(ContentStore store, String path, String property, String value) {
        int slash = property.lastIndexOf('/');
        JsonNode node = slash < 0 ? store.get(path) : store.get(path + "/" + property.substring(0, slash));
        JsonNode candidate = node == null ? null : node.get(property.substring(slash + 1));
        if (candidate == null || candidate.isNull()) {
            return false;
        }
        if (value == null) {
            return true;
        }
        if (candidate.isArray()) {
            for (JsonNode item : candidate) {
                if (value.equals(item.asText())) {
                    return true;
                }
            }
            return false;
        }
        return value.equals(candidate.asText());
    }

    private static boolean containsText(JsonNode node, String term) {
        if (node == null) {
            return false;
        }
        if (node.isTextual()) {
            return node.asText().toLowerCase(Locale.ROOT).contains(term);
        }
        for (JsonNode child : node) {
            if (containsText(child, term)) {
                return true;
            }
        }
        return false;
    }
}
