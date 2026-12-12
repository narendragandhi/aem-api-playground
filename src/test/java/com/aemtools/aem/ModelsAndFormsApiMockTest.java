package com.aemtools.aem;

import com.aemtools.aem.api.FormsApi;
import com.aemtools.aem.api.ModelsApi;
import com.aemtools.aem.client.AemApiClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ModelsAndFormsApiMockTest {

    @Mock
    private AemApiClient client;

    private final ObjectMapper mapper = new ObjectMapper();

    private JsonNode json(String s) throws IOException {
        return mapper.readTree(s.replace('\'', '"'));
    }

    private static boolean isModelQuery(String url) {
        return url != null && url.startsWith("/bin/querybuilder.json?path=%2Fconf")
            && url.contains("type=cq%3ATemplate") && url.contains("p.nodedepth=1")
            && !url.contains("orderby"); // orderby + p.guessTotal makes AEM answer 500
    }

    @Test
    void modelsListReadsTitlesAndSortsByPath() throws IOException {
        when(client.get(argThat(ModelsAndFormsApiMockTest::isModelQuery))).thenReturn(json("{'hits':["
            + "{'jcr:path':'/conf/w/settings/dam/cfm/models/b','jcr:content':{'jcr:title':'B','status':'disabled'}},"
            + "{'jcr:path':'/conf/w/settings/dam/cfm/models/a','jcr:content':{'jcr:title':'A','jcr:description':'d'}}]}"));

        List<ModelsApi.Model> models = new ModelsApi(client).list("/conf");

        assertEquals(List.of("a", "b"), models.stream().map(ModelsApi.Model::name).toList());
        assertEquals("enabled", models.get(0).status());
        assertEquals("disabled", models.get(1).status());
        assertEquals("d", models.get(0).description());
    }

    @Test
    void modelGetByNameResolvesAndOrdersFields() throws IOException {
        String path = "/conf/w/settings/dam/cfm/models/article";
        when(client.get(argThat(ModelsAndFormsApiMockTest::isModelQuery)))
            .thenReturn(json("{'hits':[{'jcr:path':'" + path + "','jcr:content':{'jcr:title':'Article'}}]}"));
        when(client.get(path + "/jcr:content.json")).thenReturn(json("{'jcr:title':'Article'}"));
        when(client.get(path + "/jcr:content/model/cq:dialog/content/items.1.json")).thenReturn(json("{"
            + "'jcr:primaryType':'nt:unstructured','maxGeneratedOrder':'20',"
            + "'2':{'listOrder':'2','name':'slug','fieldLabel':'Slug','metaType':'text-single','valueType':'string','required':'on'},"
            + "'1':{'listOrder':'1','name':'title','fieldLabel':'Title','metaType':'text-single','valueType':'string'}}"));

        ModelsApi.Model model = new ModelsApi(client).get("article", "/conf");

        assertEquals(path, model.path());
        assertEquals(List.of("title", "slug"), model.fields().stream().map(ModelsApi.Field::name).toList());
        assertFalse(model.fields().get(0).required());
        assertTrue(model.fields().get(1).required());
    }

    @Test
    void modelGetWithUnknownNameFailsClearly() throws IOException {
        when(client.get(argThat(ModelsAndFormsApiMockTest::isModelQuery))).thenReturn(json("{'hits':[]}"));

        IOException e = assertThrows(IOException.class, () -> new ModelsApi(client).get("nope", "/conf"));
        assertTrue(e.getMessage().contains("nope"));
    }

    @Test
    void formsListClassifiesAndHidesChannelAssets() throws IOException {
        String root = FormsApi.FORMS_ROOT;
        when(client.get(argThat(u -> u != null && u.contains("path=%2Fcontent%2Fdam%2Fformsanddocuments")
            && u.contains("type=dam%3AAsset")))).thenReturn(json("{'hits':["
            + "{'jcr:path':'" + root + "/w/contact','jcr:content':{'guide':'1','metadata':{'title':'Contact','formmodel':'none'}}},"
            + "{'jcr:path':'" + root + "/w/kit','jcr:content':{'metadata':{'icType':'x','dc:title':'Kit'}}},"
            + "{'jcr:path':'" + root + "/w/ic2','jcr:content':{'metadata':{'title':'IC 2'}}},"
            + "{'jcr:path':'" + root + "/w/ic2/print','jcr:content':{'guide':'1','metadata':{}}},"
            + "{'jcr:path':'" + root + "/w/footer','jcr:content':{'metadata':{'fragmentType':'documentFragment'}}},"
            + "{'jcr:path':'" + root + "/w/t.xdp','jcr:content':{'metadata':{'dc:format':'application/vnd.adobe.xdp+xml'}}}]}"));

        List<FormsApi.FormInfo> forms = new FormsApi(client).list("/content/forms/af");

        assertEquals(5, forms.size(), forms.toString());
        FormsApi.FormInfo contact = forms.stream().filter(f -> f.title().equals("Contact")).findFirst().orElseThrow();
        assertEquals("adaptive-form", contact.type());
        assertEquals("/content/forms/af/w/contact.html", contact.renderPath());
        assertEquals("interactive-communication", byPath(forms, root + "/w/kit").type());
        assertEquals("interactive-communication", byPath(forms, root + "/w/ic2").type());
        assertEquals("document-fragment", byPath(forms, root + "/w/footer").type());
        assertEquals("xdp", byPath(forms, root + "/w/t.xdp").type());
        assertNull(byPath(forms, root + "/w/kit").renderPath());
    }

    private static FormsApi.FormInfo byPath(List<FormsApi.FormInfo> forms, String path) {
        return forms.stream().filter(f -> f.path().equals(path)).findFirst().orElseThrow();
    }
}
