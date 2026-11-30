package com.lintech.aiservicesmonitor.analytics;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/services")
class HistoryController {
    private final JdbcClient database;

    HistoryController(JdbcClient database) {
        this.database = database;
    }

    @GetMapping("/{service}/history")
    List<Observation> history(@PathVariable String service, @RequestParam(defaultValue = "50") int limit) {
        if (limit < 1 || limit > 200) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be between 1 and 200");
        }
        return readSnapshots(service, "true", limit, java.util.Map.of());
    }

    @GetMapping("/{service}/changes")
    List<CatalogDiff.Change> changes(@PathVariable String service, @RequestParam UUID from, @RequestParam UUID to) {
        var pair = readSnapshots(service, "task_id IN (:from, :to)", 2, java.util.Map.of("from", from, "to", to));
        var before = pair.stream().filter(row -> row.taskId().equals(from)).findFirst();
        var after = pair.stream().filter(row -> row.taskId().equals(to)).findFirst();
        if (before.isEmpty() || after.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown snapshot for this service");
        }
        if (before.get().observedAt().isAfter(after.get().observedAt())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from must not be later than to");
        }
        return CatalogDiff.compare(before.get(), after.get());
    }

    private List<Observation> readSnapshots(String service, String selection, int limit, java.util.Map<String, ?> params) {
        return database.sql("""
                SELECT history.*, models.model, models.currency, models.price_per_million_tokens, models.output_price_per_million_tokens
                FROM (
                    SELECT task_id, observed_at, source, complete_catalog
                    FROM observation
                    WHERE service = :service AND (%s)
                    ORDER BY observed_at DESC, task_id DESC
                    LIMIT :limit
                ) history
                LEFT JOIN observation_model models USING (task_id)
                ORDER BY history.observed_at DESC, history.task_id DESC, models.model
                """.formatted(selection))
                .param("service", service)
                .param("limit", limit)
                .params(params)
                .query(rows -> {
                    var observations = new LinkedHashMap<UUID, Observation>();
                    while (rows.next()) {
                        var id = rows.getObject("task_id", UUID.class);
                        var observation = observations.get(id);
                        if (observation == null) {
                            observation = new Observation(id,
                                    rows.getObject("observed_at", OffsetDateTime.class).toInstant(),
                                    rows.getString("source"), rows.getBoolean("complete_catalog"), new ArrayList<>());
                            observations.put(id, observation);
                        }
                        String model = rows.getString("model");
                        if (model != null) {
                            observation.models().add(new Model(model, rows.getString("currency"),
                                    rows.getBigDecimal("price_per_million_tokens"), rows.getBigDecimal("output_price_per_million_tokens")));
                        }
                    }
                    return List.copyOf(observations.values());
                });
    }

    record Observation(UUID taskId, Instant observedAt, String source, boolean completeCatalog, List<Model> models) {}
    record Model(String model, String currency, BigDecimal pricePerMillionTokens, BigDecimal outputPricePerMillionTokens) {}
}
