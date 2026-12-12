package com.aemtools.aem.api;

import com.aemtools.aem.client.AemApiClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Replication over AEM's own endpoints:
 * <ul>
 *   <li>{@code POST /bin/replicate.json} with form fields {@code cmd} (Activate, Deactivate, Delete),
 *       {@code path} and optional {@code agentId}. It answers JSON with {@code status.code} and
 *       {@code status.message}.</li>
 *   <li>Status from the {@code cq:lastReplicated*} properties on the item's {@code jcr:content}.</li>
 *   <li>Agents and queues from the classic agent tree, {@code /etc/replication/agents.author}.</li>
 * </ul>
 * On AEM as a Cloud Service, {@code /bin/replicate.json} still accepts the same request and hands it
 * to Sling Content Distribution; the classic agent tree may be empty there.
 */
public class ReplicationApi {

    static final String REPLICATE = "/bin/replicate.json";
    static final String AGENTS = "/etc/replication/agents.author";

    private final AemApiClient client;
    private final ObjectMapper mapper;

    public ReplicationApi(AemApiClient client) {
        this.client = client;
        this.mapper = client.getObjectMapper();
    }

    /**
     * Activates a path.
     *
     * @param path  the page, asset or node path
     * @param agent a replication agent id, or null/blank for every enabled agent
     * @return true when AEM accepted the request
     * @throws IOException if AEM rejects the request; the message is AEM's status message
     */
    public boolean publish(String path, String agent) throws IOException {
        return replicate("Activate", path, agent);
    }

    /**
     * Activates several paths, one request each, stopping at the first failure.
     */
    public boolean publish(List<String> paths) throws IOException {
        for (String path : paths) {
            replicate("Activate", path, null);
        }
        return true;
    }

    public boolean unpublish(String path, String agent) throws IOException {
        return replicate("Deactivate", path, agent);
    }

    public boolean delete(String path) throws IOException {
        return replicate("Delete", path, null);
    }

    boolean replicate(String cmd, String path, String agent) throws IOException {
        if (path == null || path.isBlank()) {
            throw new IllegalArgumentException("path is required");
        }
        Map<String, Object> form = new LinkedHashMap<>();
        form.put("_charset_", "utf-8");
        form.put("cmd", cmd);
        form.put("path", path);
        if (agent != null && !agent.isBlank()) {
            form.put("agentId", agent);
        }
        String raw;
        int httpCode;
        try {
            AemApiClient.RawResponse response = client.postForm(REPLICATE, form);
            raw = response.body();
            httpCode = response.statusCode();
        } catch (IOException e) {
            // postForm throws "HTTP <code>: <body>" for non-2xx; the body still carries AEM's status message.
            String msg = String.valueOf(e.getMessage());
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^HTTP (\\d{3}): (.*)$",
                java.util.regex.Pattern.DOTALL).matcher(msg);
            if (!m.matches()) {
                throw e;
            }
            httpCode = Integer.parseInt(m.group(1));
            raw = m.group(2);
        }
        JsonNode body = parse(raw);
        int code = body.path("status.code").asInt(httpCode);
        if (code < 200 || code >= 300) {
            throw new IOException(cmd + " failed for " + path + ": "
                + body.path("status.message").asText("HTTP " + code).trim());
        }
        return true;
    }

    /**
     * Reads the last replication action recorded on a page or asset.
     */
    public ReplicationStatus getStatus(String path) throws IOException {
        JsonNode content;
        try {
            content = client.get(path + "/jcr:content.json");
        } catch (IOException e) {
            if (!String.valueOf(e.getMessage()).startsWith("Not found")) {
                throw e;
            }
            content = client.get(path + ".json"); // nodes without jcr:content keep the mixin on the node itself
        }
        ReplicationStatus status = new ReplicationStatus();
        status.setPath(path);
        String action = content.path("cq:lastReplicationAction").asText("");
        status.setLastAction(action.isEmpty() ? null : action);
        status.setPublished("Activate".equals(action));
        status.setLastPublished(content.path("cq:lastReplicated").asText(null));
        status.setLastPublishedBy(content.path("cq:lastReplicatedBy").asText(null));
        return status;
    }

    /**
     * Lists the classic replication agents on author.
     */
    public List<ReplicationAgent> listAgents() throws IOException {
        List<ReplicationAgent> agents = new ArrayList<>();
        JsonNode tree = client.get(AGENTS + ".2.json");
        Iterator<Map.Entry<String, JsonNode>> fields = tree.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            JsonNode content = entry.getValue().path("jcr:content");
            if (entry.getKey().equals("jcr:content") || !content.isObject()) {
                continue;
            }
            ReplicationAgent agent = new ReplicationAgent();
            agent.setId(entry.getKey());
            agent.setName(content.path("jcr:title").asText(entry.getKey()));
            agent.setEnabled(content.path("enabled").asText("false").equalsIgnoreCase("true"));
            agent.setTransportURI(content.path("transportUri").asText(""));
            agents.add(agent);
        }
        return agents;
    }

    /** Queue of the default {@code publish} agent. */
    public QueueStatus getQueueStatus() throws IOException {
        return getQueueStatus("publish");
    }

    /**
     * Reads a classic agent's queue. Items that have been attempted at least once and are still
     * queued are counted as retrying (reported as failed), since AEM keeps failed items in the queue.
     */
    public QueueStatus getQueueStatus(String agentId) throws IOException {
        JsonNode response = client.get(queuePath(agentId));
        QueueStatus status = new QueueStatus();
        JsonNode queue = response.path("queue");
        int retrying = 0;
        for (JsonNode item : queue) {
            if (item.path("numProcessed").asInt(0) > 0) {
                retrying++;
            }
        }
        status.setQueuedItems(queue.size());
        status.setProcessingItems(queue.size() > 0 ? 1 : 0); // classic queues process one item at a time
        status.setFailedItems(retrying);
        return status;
    }

    /** Clears the default {@code publish} agent's queue. */
    public boolean clearQueue() throws IOException {
        return clearQueue("publish");
    }

    public boolean clearQueue(String agentId) throws IOException {
        client.postForm(queuePath(agentId), Map.of("cmd", "clear"));
        return true;
    }

    static String queuePath(String agentId) {
        if (agentId == null || !agentId.matches("[A-Za-z0-9_-]+")) {
            throw new IllegalArgumentException("invalid agent id: " + agentId);
        }
        return AGENTS + "/" + agentId + "/jcr:content.queue.json";
    }

    private JsonNode parse(String body) {
        try {
            return mapper.readTree(body == null || body.isBlank() ? "{}" : body);
        } catch (IOException e) {
            return mapper.createObjectNode();
        }
    }

    public static class ReplicationStatus {
        private String path;
        private boolean published;
        private String lastAction;
        private String lastPublished;
        private String lastPublishedBy;

        public String getPath() { return path; }
        public void setPath(String path) { this.path = path; }
        public boolean isPublished() { return published; }
        public void setPublished(boolean published) { this.published = published; }
        public String getLastAction() { return lastAction; }
        public void setLastAction(String lastAction) { this.lastAction = lastAction; }
        public String getLastPublished() { return lastPublished; }
        public void setLastPublished(String lastPublished) { this.lastPublished = lastPublished; }
        public String getLastPublishedBy() { return lastPublishedBy; }
        public void setLastPublishedBy(String lastPublishedBy) { this.lastPublishedBy = lastPublishedBy; }
    }

    public static class QueueStatus {
        private int queuedItems;
        private int processingItems;
        private int failedItems;

        public int getQueuedItems() { return queuedItems; }
        public void setQueuedItems(int queuedItems) { this.queuedItems = queuedItems; }
        public int getProcessingItems() { return processingItems; }
        public void setProcessingItems(int processingItems) { this.processingItems = processingItems; }
        public int getFailedItems() { return failedItems; }
        public void setFailedItems(int failedItems) { this.failedItems = failedItems; }
    }

    public static class ReplicationAgent {
        private String id;
        private String name;
        private boolean enabled;
        private String transportURI;

        public String getId() { return id; }
        public void setId(String id) { this.id = id; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getTransportURI() { return transportURI; }
        public void setTransportURI(String transportURI) { this.transportURI = transportURI; }
    }
}
