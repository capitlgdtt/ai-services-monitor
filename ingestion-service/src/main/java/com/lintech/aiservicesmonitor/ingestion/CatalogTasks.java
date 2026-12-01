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
    private static final URI DIRECTORY = URI.create("https://models.dev/api.json");
    private static final URI HUGGINGFACE = URI.create("https://huggingface.co/pricing");
    private static final java.util.List<String> PROVIDERS = java.util.List.of("openai","anthropic","google","mistral",
            "cohere","togetherai","fireworks-ai","xai");
    private final CatalogClient modelsDev = new CatalogClient("models-dev");
    private static final URI VESELO = URI.create("https://veselo.ai/docs/models");
    private final CatalogClient veselo = new CatalogClient("veselo");
    @PostMapping("/api/v1/sources/veselo/collect")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Receipt rublePrices(@RequestParam UUID taskId) {
        return publish(taskId,"veselo",VESELO,veselo.fetch(VESELO, PriceCatalog::veselo));
    }

    private final CatalogClient huggingFace = new CatalogClient("huggingface");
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

    @PostMapping("/api/v1/sources/models-dev/collect")
    @ResponseStatus(HttpStatus.ACCEPTED)
    java.util.List<Receipt> directory(@RequestParam UUID taskId) {
        var directory = modelsDev.fetch(DIRECTORY, body -> json.readTree(body));
        var results = new java.util.ArrayList<Receipt>();
        for (String provider : PROVIDERS) {
            UUID child = UUID.nameUUIDFromBytes((taskId + ":" + provider).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            results.add(publish(child, provider, DIRECTORY, PriceCatalog.directory(directory.path(provider))));
        }
        return results;
    }

    @PostMapping("/api/v1/sources/huggingface/collect")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Receipt subscription(@RequestParam UUID taskId) {
        return publish(taskId, "huggingface", HUGGINGFACE, huggingFace.fetch(HUGGINGFACE, PriceCatalog::subscription));
    }

    private Receipt publish(UUID taskId, String service, URI source, PriceCatalog catalog) {
        var task = new ObservationTask(taskId, service, Instant.now(),
                source.toString(), catalog.prices(), source.equals(OPENROUTER) || source.equals(DEEPINFRA), catalog.tariffs());
        publisher.publish(task);
        return new Receipt(taskId, catalog.prices().size() - catalog.unpriced(), catalog.unpriced());
    }

    record Receipt(UUID taskId, int pricedModels, int modelsWithoutFixedInputPrice) {}
}
