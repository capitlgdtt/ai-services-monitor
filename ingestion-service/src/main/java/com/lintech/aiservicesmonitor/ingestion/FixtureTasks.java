package com.lintech.aiservicesmonitor.ingestion;

import com.lintech.aiservicesmonitor.shared.ObservationTask;
import com.lintech.aiservicesmonitor.shared.ObservationTask.ModelPrice;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/fixture-tasks")
class FixtureTasks {
    private final TaskPublisher publisher;

    FixtureTasks(TaskPublisher publisher) {
        this.publisher = publisher;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    Accepted submit(@Valid @RequestBody Request request) {
        List<ModelPrice> models = switch (request.snapshot()) {
            case baseline -> List.of(price("text-small", "0.25"), price("text-legacy", "0.50"));
            case variable -> List.of(new ModelPrice("text-small", "usd", null, 1000, BigDecimal.ONE), price("text-large", "0.80"));
            case updated -> List.of(price("text-small", "0.20"), price("text-large", "0.80"));
        };
        var task = new ObservationTask(request.taskId(), "demo-ai", request.observedAt(),
                ObservationTask.FIXTURE_SOURCE, models, true);
        publisher.publish(task);
        return new Accepted(task.taskId(), task.source());
    }

    enum Snapshot { baseline, updated, variable }

    record Request(@NotNull UUID taskId, @NotNull Instant observedAt, @NotNull Snapshot snapshot) {}
    record Accepted(UUID taskId, String source) {}

    private ModelPrice price(String model, String amount) {
        return new ModelPrice(model, "usd", new BigDecimal(amount), 1000);
    }
}
