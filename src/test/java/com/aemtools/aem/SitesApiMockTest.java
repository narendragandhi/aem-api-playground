package com.aemtools.aem;

import com.aemtools.aem.api.SitesApi;
import com.aemtools.aem.api.SitesApi.PageInfo;
import com.aemtools.aem.client.AemApiClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SitesApiMockTest {

    @Mock
    private AemApiClient client;

    private final ObjectMapper mapper = new ObjectMapper();

    private JsonNode json(String s) throws Exception {
        return mapper.readTree(s.replace('\'', '"'));
    }

    @Test
    void listSitesKeepsOnlyPagesUnderContent() throws Exception {
        when(client.get("/content.2.json")).thenReturn(json("{'jcr:primaryType':'sling:OrderedFolder',"
            + "'wknd':{'jcr:primaryType':'cq:Page','jcr:content':{'jcr:title':'WKND'}},"
            + "'dam':{'jcr:primaryType':'sling:Folder'},"
            + "'cq:tags':{'jcr:primaryType':'cq:Tag'},"
            + "'notitle':{'jcr:primaryType':'cq:Page'}}"));

        List<PageInfo> sites = new SitesApi(client).listSites();

        assertEquals(List.of(
            new PageInfo("/content/wknd", "WKND", 1),
            new PageInfo("/content/notitle", "", 1)), sites);
    }

    @Test
    void listPagesWalksNestedPagesToTheRequestedDepth() throws Exception {
        when(client.get("/content/wknd.3.json")).thenReturn(json("{'jcr:primaryType':'cq:Page',"
            + "'jcr:content':{'jcr:primaryType':'cq:PageContent','jcr:title':'WKND'},"
            + "'us':{'jcr:primaryType':'cq:Page','jcr:content':{'jcr:title':'US'},"
            + "  'en':{'jcr:primaryType':'cq:Page','jcr:content':{'jcr:title':'English'}}},"
            + "'ca':{'jcr:primaryType':'cq:Page'}}"));

        List<PageInfo> pages = new SitesApi(client).listPages("/content/wknd/", 2);

        assertEquals(List.of(
            new PageInfo("/content/wknd/us", "US", 1),
            new PageInfo("/content/wknd/us/en", "English", 2),
            new PageInfo("/content/wknd/ca", "", 1)), pages);
    }

    @Test
    void depthBelowOneStillListsDirectChildren() throws Exception {
        when(client.get("/content/wknd.2.json")).thenReturn(json("{'a':{'jcr:primaryType':'cq:Page'}}"));

        assertEquals(1, new SitesApi(client).listPages("/content/wknd", 0).size());
    }
}
