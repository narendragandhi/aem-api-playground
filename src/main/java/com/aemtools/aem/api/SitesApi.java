package com.aemtools.aem.api;

import com.aemtools.aem.client.AemApiClient;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Read-only Sites browsing over the Sling default JSON renderer
 * ({@code path.N.json}), so it works on AEM 6.x, AMS and AEM as a Cloud Service
 * without installing anything on the instance.
 */
public class SitesApi {

    /** A page found while walking the content tree. */
    public record PageInfo(String path, String title, int level) { }

    private final AemApiClient client;

    public SitesApi(AemApiClient client) {
        this.client = client;
    }

    /**
     * Lists site roots: the {@code cq:Page} children of {@code /content}.
     *
     * @return the site roots with their titles
     * @throws IOException if the request fails
     */
    public List<PageInfo> listSites() throws IOException {
        return listPages("/content", 1);
    }

    /**
     * Lists the {@code cq:Page} descendants of a path, depth-first.
     *
     * @param root  the path to start from (not included in the result)
     * @param depth how many page levels below {@code root} to include (at least 1)
     * @return the pages, in repository order
     * @throws IOException if the request fails
     */
    public List<PageInfo> listPages(String root, int depth) throws IOException {
        int levels = Math.max(1, depth);
        String path = root.endsWith("/") && root.length() > 1 ? root.substring(0, root.length() - 1) : root;
        // Each page level needs one extra JSON level so jcr:content/jcr:title is included.
        JsonNode tree = client.get(path + "." + (levels + 1) + ".json");
        List<PageInfo> pages = new ArrayList<>();
        collect(tree, path, 1, levels, pages);
        return pages;
    }

    private static void collect(JsonNode node, String path, int level, int maxLevel, List<PageInfo> out) {
        if (node == null || level > maxLevel) {
            return;
        }
        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> child = fields.next();
            JsonNode value = child.getValue();
            if (!value.isObject() || !"cq:Page".equals(value.path("jcr:primaryType").asText())) {
                continue;
            }
            String childPath = ("/".equals(path) ? "" : path) + "/" + child.getKey();
            String title = value.path("jcr:content").path("jcr:title").asText("");
            out.add(new PageInfo(childPath, title, level));
            collect(value, childPath, level + 1, maxLevel, out);
        }
    }
}
