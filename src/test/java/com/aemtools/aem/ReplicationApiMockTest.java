package com.aemtools.aem;

import com.aemtools.aem.api.ReplicationApi;
import com.aemtools.aem.client.AemApiClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.IOException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ReplicationApiMockTest {

    @Mock
    private AemApiClient client;

    private final ObjectMapper mapper = new ObjectMapper();
    private ReplicationApi api;

    @BeforeEach
    void setUp() {
        when(client.getObjectMapper()).thenReturn(mapper);
        api = new ReplicationApi(client);
    }

    private JsonNode json(String s) throws IOException {
        return mapper.readTree(s.replace('\'', '"'));
    }

    @Test
    @SuppressWarnings("unchecked")
    void publishSendsTheFormFieldsTheReplicateServletReads() throws IOException {
        when(client.postForm(eq("/bin/replicate.json"), anyMap())).thenReturn(new AemApiClient.RawResponse(200,
            "{\"status.code\":200,\"status.message\":\"Replication started for /content/a\\n\"}"));

        assertTrue(api.publish("/content/a", null));

        ArgumentCaptor<Map<String, Object>> form = ArgumentCaptor.forClass(Map.class);
        verify(client).postForm(eq("/bin/replicate.json"), form.capture());
        assertEquals("Activate", form.getValue().get("cmd"));
        assertEquals("/content/a", form.getValue().get("path"));
        assertFalse(form.getValue().containsKey("agentId"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void unpublishWithAgentSendsDeactivateAndAgentId() throws IOException {
        when(client.postForm(eq("/bin/replicate.json"), anyMap()))
            .thenReturn(new AemApiClient.RawResponse(200, "{\"status.code\":200}"));

        api.unpublish("/content/a", "publish2");

        ArgumentCaptor<Map<String, Object>> form = ArgumentCaptor.forClass(Map.class);
        verify(client).postForm(eq("/bin/replicate.json"), form.capture());
        assertEquals("Deactivate", form.getValue().get("cmd"));
        assertEquals("publish2", form.getValue().get("agentId"));
    }

    @Test
    void servletErrorSurfacesAemsMessage() throws IOException {
        when(client.postForm(eq("/bin/replicate.json"), anyMap())).thenThrow(new IOException(
            "HTTP 500: {\"status.code\":500,\"status.message\":\"Error: Replicaiton Agent [publish] has invalid agent userId\"}"));

        IOException e = assertThrows(IOException.class, () -> api.publish("/content/a", null));
        assertTrue(e.getMessage().contains("invalid agent userId"), e.getMessage());
        assertTrue(e.getMessage().startsWith("Activate failed for /content/a"), e.getMessage());
    }

    @Test
    void statusReadsLastReplicationProperties() throws IOException {
        when(client.get("/content/a/jcr:content.json")).thenReturn(json("{'cq:lastReplicationAction':'Activate',"
            + "'cq:lastReplicated':'Sat Nov 28 2026 00:35:08 GMT-0500','cq:lastReplicatedBy':'admin'}"));

        ReplicationApi.ReplicationStatus status = api.getStatus("/content/a");

        assertTrue(status.isPublished());
        assertEquals("Activate", status.getLastAction());
        assertEquals("admin", status.getLastPublishedBy());
    }

    @Test
    void statusOfNeverReplicatedItemHasNoAction() throws IOException {
        when(client.get("/content/a/jcr:content.json")).thenReturn(json("{'jcr:title':'A'}"));

        ReplicationApi.ReplicationStatus status = api.getStatus("/content/a");

        assertFalse(status.isPublished());
        assertNull(status.getLastAction());
    }

    @Test
    void statusFallsBackToTheNodeWhenThereIsNoJcrContent() throws IOException {
        when(client.get("/content/cq:tags/x/jcr:content.json")).thenThrow(new IOException("Not found: x"));
        when(client.get("/content/cq:tags/x.json")).thenReturn(json("{'cq:lastReplicationAction':'Deactivate'}"));

        ReplicationApi.ReplicationStatus status = api.getStatus("/content/cq:tags/x");

        assertFalse(status.isPublished());
        assertEquals("Deactivate", status.getLastAction());
    }

    @Test
    void queueCountsItemsAndRetries() throws IOException {
        when(client.get("/etc/replication/agents.author/publish/jcr:content.queue.json")).thenReturn(json(
            "{'metaData':{},'queue':[{'path':'/a','numProcessed':3},{'path':'/b','numProcessed':0}]}"));

        ReplicationApi.QueueStatus status = api.getQueueStatus();

        assertEquals(2, status.getQueuedItems());
        assertEquals(1, status.getProcessingItems());
        assertEquals(1, status.getFailedItems());
    }

    @Test
    void agentsAreReadFromTheClassicAgentTree() throws IOException {
        when(client.get("/etc/replication/agents.author.2.json")).thenReturn(json("{'jcr:primaryType':'cq:Page',"
            + "'jcr:content':{'jcr:title':'Agents on author'},"
            + "'publish':{'jcr:content':{'jcr:title':'Default Agent','enabled':'true','transportUri':'http://p/bin/receive'}},"
            + "'flush':{'jcr:content':{'enabled':'false'}}}"));

        var agents = api.listAgents();

        assertEquals(2, agents.size());
        assertEquals("publish", agents.get(0).getId());
        assertTrue(agents.get(0).isEnabled());
        assertFalse(agents.get(1).isEnabled());
    }

    @Test
    void agentIdIsValidatedBeforeBuildingAQueuePath() {
        assertThrows(IllegalArgumentException.class, () -> api.getQueueStatus("../../content"));
    }
}
