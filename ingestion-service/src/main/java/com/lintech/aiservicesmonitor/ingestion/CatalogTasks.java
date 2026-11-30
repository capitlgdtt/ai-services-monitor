package com.lintech.aiservicesmonitor.ingestion;

import com.lintech.aiservicesmonitor.shared.ObservationTask;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.net.URI;
import tools.jackson.databind.ObjectMapper;
import java.util.UUID;

@RestController
class CatalogTasks {
    private static final URI OPENROUTER = URI.create("https://openrouter.ai/api/v1/models");
    private static final URI DEEPINFRA = URI.create("https://api.deepinfra.com/models/list");
    private final CatalogClient openRouter = new CatalogClient("openrouter");
    private final CatalogClient deepInfra = new CatalogClient("deepinfra");
    private final ObjectMapper json;
    private final TaskPublisher publisher;

    CatalogTasks(ObjectMapper json, TaskPublisher publisher) {
        this.json = json;
        this.publisher = publisher;
    }

    @PostMapping("/api/v1/sources/openrouter/collect")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Receipt collectOpenRouter(@RequestParam UUID taskId) {
        var catalog = openRouter.fetch(OPENROUTER, body -> PriceCatalog.openRouter(json, body));
        return publish(taskId, "openrouter", OPENROUTER, catalog);
    }

    @PostMapping("/api/v1/sources/deepinfra/collect")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Receipt collectDeepInfra(@RequestParam UUID taskId) {
        var catalog = deepInfra.fetch(DEEPINFRA, body -> PriceCatalog.deepInfra(json, body, Instant.now()));
        return publish(taskId, "deepinfra", DEEPINFRA, catalog);
    }

    private Receipt publish(UUID taskId, String service, URI source, PriceCatalog catalog) {
        var task = new ObservationTask(taskId, service, Instant.now(),
                source.toString(), catalog.prices(), true);
        publisher.publish(task);
        return new Receipt(taskId, catalog.prices().size() - catalog.unpriced(), catalog.unpriced());
    }

    record Receipt(UUID taskId, int pricedModels, int modelsWithoutFixedInputPrice) {}
}
