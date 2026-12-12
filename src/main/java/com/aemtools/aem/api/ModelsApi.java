package com.aemtools.aem.api;

import com.aemtools.aem.client.AemApiClient;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Read-only access to Content Fragment Models, which AEM stores as {@code cq:Template} nodes under
 * {@code /conf/<config>/settings/dam/cfm/models}. Works on 6.5 and Cloud Service: it uses Query
 * Builder and the Sling JSON renderer, not the Cloud-only Sites OpenAPI.
 */
public class ModelsApi {

    static final String MODEL_RESOURCE_TYPE = "dam/cfm/models/console/components/data/entity/default";

    /** A model and, for {@link #get}, its fields in authoring order. */
    public record Model(String path, String name, String title, String description, String status,
                        List<Field> fields) { }

    /** One field of a model as defined in its form-builder dialog. */
    public record Field(String name, String label, String type, String valueType, boolean required) { }

    private final AemApiClient client;

    public ModelsApi(AemApiClient client) {
        this.client = client;
    }

    /**
     * Lists the models under a configuration root.
     *
     * @param root e.g. {@code /conf} or {@code /conf/wknd-shared}
     */
    public List<Model> list(String root) throws IOException {
        String query = QueryApi.buildQueryPath(root == null || root.isBlank() ? "/conf" : root, "cq:Template",
            List.of("property=jcr:content/sling:resourceType", "property.value=" + MODEL_RESOURCE_TYPE,
                "p.nodedepth=1"), -1); // no orderby: with the p.guessTotal an unbounded query adds, AEM answers 500
        JsonNode response = client.get(query);
        List<Model> models = new ArrayList<>();
        for (JsonNode hit : response.path("hits")) {
            String path = hit.path("jcr:path").asText(hit.path("path").asText(""));
            if (path.isEmpty()) {
                continue;
            }
            JsonNode content = hit.path("jcr:content");
            models.add(new Model(path, name(path), content.path("jcr:title").asText(name(path)),
                content.path("jcr:description").asText(""), status(content), List.of()));
        }
        models.sort(Comparator.comparing(Model::path));
        return models;
    }

    /**
     * Reads one model with its fields.
     *
     * @param ref the model path, or a model name to look up under {@code root}
     */
    public Model get(String ref, String root) throws IOException {
        String path = ref.startsWith("/") ? ref : resolve(ref, root);
        JsonNode content = client.get(path + "/jcr:content.json");
        JsonNode items = client.get(path + "/jcr:content/model/cq:dialog/content/items.1.json");
        List<Map.Entry<Integer, Field>> ordered = new ArrayList<>();
        Iterator<Map.Entry<String, JsonNode>> it = items.fields();
        while (it.hasNext()) {
            JsonNode item = it.next().getValue();
            if (!item.isObject() || !item.has("metaType")) {
                continue;
            }
            String required = item.path("required").asText("");
            ordered.add(Map.entry(item.path("listOrder").asInt(Integer.MAX_VALUE), new Field(
                item.path("name").asText(""), item.path("fieldLabel").asText(""), item.path("metaType").asText(""),
                item.path("valueType").asText(""), required.equals("on") || required.equals("true"))));
        }
        ordered.sort(Comparator.comparingInt(Map.Entry::getKey));
        return new Model(path, name(path), content.path("jcr:title").asText(name(path)),
            content.path("jcr:description").asText(""), status(content),
            ordered.stream().map(Map.Entry::getValue).toList());
    }

    private String resolve(String name, String root) throws IOException {
        List<String> matches = list(root).stream().map(Model::path).filter(p -> name(p).equals(name)).toList();
        if (matches.isEmpty()) {
            throw new IOException("No Content Fragment Model named '" + name + "' under "
                + (root == null ? "/conf" : root));
        }
        if (matches.size() > 1) {
            throw new IOException("Model name '" + name + "' is ambiguous, use a path: " + matches);
        }
        return matches.get(0);
    }

    private static String status(JsonNode content) {
        // Disabled and draft models carry a status property; enabled ones usually have none.
        return content.path("status").asText("enabled");
    }

    private static String name(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }
}
