package com.aemtools.aem.api;

import com.aemtools.aem.client.AemApiClient;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Read-only listing of the Forms Manager tree, {@code /content/dam/formsanddocuments}, where AEM keeps
 * one {@code dam:Asset} per adaptive form, interactive communication, XDP and PDF template.
 */
public class FormsApi {

    public static final String FORMS_ROOT = "/content/dam/formsanddocuments";
    static final String AF_ROOT = "/content/forms/af";

    /** One Forms Manager entry. {@code renderPath} is set for adaptive forms only. */
    public record FormInfo(String path, String title, String type, String formModel, String renderPath) { }

    private final AemApiClient client;

    public FormsApi(AemApiClient client) {
        this.client = client;
    }

    /**
     * Lists forms under a Forms Manager folder. An {@code /content/forms/af/...} path is accepted too
     * and mapped to its Forms Manager folder.
     */
    public List<FormInfo> list(String folder) throws IOException {
        String root = toFormsManagerPath(folder);
        String query = QueryApi.buildQueryPath(root, "dam:Asset", List.of("p.nodedepth=2"), -1);
        List<FormInfo> forms = new ArrayList<>();
        for (JsonNode hit : client.get(query).path("hits")) {
            String path = hit.path("jcr:path").asText("");
            if (path.isEmpty() || path.contains("/jcr:content/")) {
                continue;
            }
            JsonNode content = hit.path("jcr:content");
            JsonNode metadata = content.path("metadata");
            String type = type(path, content, metadata);
            String title = firstNonBlank(metadata.path("title").asText(""), metadata.path("dc:title").asText(""),
                path.substring(path.lastIndexOf('/') + 1));
            String renderPath = "adaptive-form".equals(type) && path.startsWith(FORMS_ROOT + "/")
                ? AF_ROOT + path.substring(FORMS_ROOT.length()) + ".html" : null;
            forms.add(new FormInfo(path, title, type, metadata.path("formmodel").asText(""), renderPath));
        }
        // Channels of an interactive communication (e.g. .../my-ic/print) are assets nested inside it.
        java.util.Set<String> paths = new java.util.HashSet<>();
        forms.forEach(f -> paths.add(f.path()));
        java.util.Set<String> withChannels = new java.util.HashSet<>();
        forms.forEach(f -> {
            String parent = f.path().substring(0, f.path().lastIndexOf('/'));
            if (paths.contains(parent)) {
                withChannels.add(parent);
            }
        });
        forms.removeIf(f -> paths.contains(f.path().substring(0, f.path().lastIndexOf('/'))));
        // An asset with channel assets inside it is an interactive communication, whatever its metadata says.
        forms.replaceAll(f -> withChannels.contains(f.path()) && "other".equals(f.type())
            ? new FormInfo(f.path(), f.title(), "interactive-communication", f.formModel(), null) : f);
        forms.sort(Comparator.comparing(FormInfo::path));
        return forms;
    }

    static String toFormsManagerPath(String folder) {
        if (folder == null || folder.isBlank()) {
            return FORMS_ROOT;
        }
        if (folder.equals(AF_ROOT) || folder.startsWith(AF_ROOT + "/")) {
            return FORMS_ROOT + folder.substring(AF_ROOT.length());
        }
        return folder;
    }

    static String type(String path, JsonNode content, JsonNode metadata) {
        if (metadata.has("icType") || metadata.path("guideComponentType").asText("").contains("interactivecommunication")) {
            return "interactive-communication";
        }
        String fragmentType = metadata.path("fragmentType").asText("");
        if ("documentFragment".equals(fragmentType)
            || metadata.path("guideComponentType").asText("").endsWith("/documentfragment")) {
            return "document-fragment";
        }
        if (!fragmentType.isEmpty()) {
            return "form-fragment";
        }
        if ("1".equals(content.path("guide").asText(""))) {
            return "adaptive-form";
        }
        String format = metadata.path("dc:format").asText("").toLowerCase();
        String lower = path.toLowerCase();
        if (format.contains("xdp") || lower.endsWith(".xdp")) {
            return "xdp";
        }
        if (format.contains("pdf") || lower.endsWith(".pdf")) {
            return "pdf";
        }
        return "other";
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return "";
    }
}
