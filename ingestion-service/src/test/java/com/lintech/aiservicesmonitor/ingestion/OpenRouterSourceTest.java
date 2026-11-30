package com.lintech.aiservicesmonitor.ingestion;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class OpenRouterSourceTest {
    private HttpServer server;
    private URI models;
    private final AtomicInteger calls = new AtomicInteger();
    private final CatalogClient source = new CatalogClient("openrouter");
    private PriceCatalog fetch() {
        return source.fetch(models, body -> PriceCatalog.openRouter(new JsonMapper(), body));
    }
    private String robots = "User-agent: *\nAllow: /";
    private int firstStatus = 200;
    private String body = """
            {"data":[{"id":"Free","pricing":{"prompt":"0"}},{"id":"paid","pricing":{"prompt":"0.000001"}},
                     {"id":"route","pricing":{"prompt":"-1"}}]}
            """;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            boolean rules = exchange.getRequestURI().getPath().equals("/robots.txt");
            byte[] bytes = (rules ? robots : body).getBytes(StandardCharsets.UTF_8);
            int status = !rules && calls.incrementAndGet() == 1 ? firstStatus : 200;
            exchange.sendResponseHeaders(status, bytes.length);
            try (var stream = exchange.getResponseBody()) { stream.write(bytes); }
        });
        server.start();
        models = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/api/v1/models");
    }

    @AfterEach
    void stop() { server.stop(0); }

    @Test
    void retriesTemporaryFailureAndKeepsFreeModels() {
        firstStatus = 503;
        var catalog = fetch();
        assertEquals(2, calls.get());
        assertEquals(3, catalog.prices().size());
        assertNull(catalog.prices().getLast().amount());
        assertEquals(0, catalog.prices().getFirst().amount().signum());
        assertEquals(1, catalog.unpriced());
        assertEquals(429, assertThrows(ResponseStatusException.class, () -> fetch())
                .getStatusCode().value());
    }

    @Test
    void respectsRobotsDisallowBeforeFetchingModels() {
        robots = "User-agent: *\nDisallow: /api/";
        assertThrows(ResponseStatusException.class, () -> fetch());
        assertEquals(0, calls.get());
    }

    @Test
    void rejectsMalformedSnapshot() {
        body = "{\"data\":[{\"id\":\"x\",\"pricing\":{\"prompt\":\"invalid\"}}]}";
        assertThrows(ResponseStatusException.class, () -> fetch());
        assertEquals(1, calls.get());
    }
}
