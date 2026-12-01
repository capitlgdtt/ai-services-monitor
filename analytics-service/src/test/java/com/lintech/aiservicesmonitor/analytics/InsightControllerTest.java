package com.lintech.aiservicesmonitor.analytics;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.Test;
import java.net.URI;
import java.util.*;
import tools.jackson.databind.json.JsonMapper;
import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InsightControllerTest {
    @Test
    void summaryKeepsCountsFromEvidenceAndRejectsUnknownLlmLabels() {
        var server=new WireMockServer(options().dynamicPort());
        server.start();
        try {
            UUID a=UUID.randomUUID(), b=UUID.randomUUID();
            var history=mock(HistoryController.class);
            when(history.changes("sample",a,b)).thenReturn(List.of(new CatalogDiff.Change("demo","added",null,null,null)));
            var controller=new InsightController(null,history,new JsonMapper(),URI.create(server.baseUrl()+"/chat"),"test");
            for(String label:List.of("added","invented")) {
                server.stubFor(post("/chat").willReturn(okJson("{\"choices\":[{\"message\":{\"content\":\"{\\\"label\\\":\\\""+label+"\\\"}\"}}]}")));
                if(label.equals("added")) assertEquals(Map.of("added",1L),controller.summary("sample",a,b).get("eventCounts"));
                else assertThrows(org.springframework.web.server.ResponseStatusException.class,()->controller.summary("sample",a,b));
            }
        } finally { server.stop(); }
    }
}
