package com.lintech.aiservicesmonitor.ingestion;

import com.lintech.aiservicesmonitor.shared.ObservationTask;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.UUID;

@RestController
class OpenRouterTasks {
    private final OpenRouterSource source;
    private final TaskPublisher publisher;

    OpenRouterTasks(OpenRouterSource source, TaskPublisher publisher) {
        this.source = source;
        this.publisher = publisher;
    }

    @PostMapping("/api/v1/sources/openrouter/collect")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Receipt collect(@RequestParam UUID taskId) {
        var catalog = source.fetch(OpenRouterSource.MODELS);
        var task = new ObservationTask(taskId, "openrouter", Instant.now(),
                OpenRouterSource.MODELS.toString(), catalog.prices(), true);
        publisher.publish(task);
        return new Receipt(taskId, catalog.prices().size() - catalog.unpriced(), catalog.unpriced());
    }

    record Receipt(UUID taskId, int pricedModels, int modelsWithoutFixedInputPrice) {}
}
