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
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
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
        return readSnapshots(service, "true", limit, Map.of());
    }

    @GetMapping("/{service}/changes")
    List<CatalogDiff.Change> changes(@PathVariable String service, @RequestParam UUID from, @RequestParam UUID to) {
        var pair = readSnapshots(service, "task_id IN (:from, :to)", 2, Map.of("from", from, "to", to));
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

    @GetMapping("/comparison")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Comparison compareServices(@RequestParam String left, @RequestParam String right,
                                      @RequestParam(required = false) Instant at) {
        if (left.equals(right) || left.isBlank() || right.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select two different services");
        }
        Instant cutoff = at == null ? Instant.now() : at;
        var first = latestAt(left, cutoff);
        var second = latestAt(right, cutoff);
        return compare(left, first, right, second);
    }

    private Observation latestAt(String service, Instant cutoff) {
        var timestamp = cutoff.atOffset(java.time.ZoneOffset.UTC);
        return readSnapshots(service, "observed_at <= :cutoff", 1, Map.of("cutoff", timestamp)).stream()
                .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No snapshot for " + service + " at the requested time"));
    }

    static Comparison compare(String left, Observation first, String right, Observation second) {
        Map<String, Model> rightModels = second.models().stream()
                .collect(Collectors.toMap(Model::model, Function.identity()));
        var pairs = new ArrayList<PricePair>();
        for (Model a : first.models()) {
            Model b = rightModels.get(a.model());
            if (b == null || !a.currency().equals(b.currency())) continue;
            boolean input = a.pricePerMillionTokens() != null && b.pricePerMillionTokens() != null;
            boolean output = a.outputPricePerMillionTokens() != null && b.outputPricePerMillionTokens() != null;
            if (input || output) pairs.add(new PricePair(a, b));
        }
        return new Comparison(new Snapshot(left, first.taskId(), first.observedAt(), first.source()),
                new Snapshot(right, second.taskId(), second.observedAt(), second.source()), "per_million_tokens", pairs);
    }

    record Snapshot(String service, UUID taskId, Instant observedAt, String source) {}
    record PricePair(Model left, Model right) {}
    record Comparison(Snapshot left, Snapshot right, String unit, List<PricePair> models) {}

    private List<Observation> readSnapshots(String service, String selection, int limit, Map<String, ?> params) {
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
