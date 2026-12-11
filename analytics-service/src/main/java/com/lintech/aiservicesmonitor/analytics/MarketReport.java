package com.lintech.aiservicesmonitor.analytics;

import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;

import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/market")
class MarketReport {
    private final JdbcClient db;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final ExchangeRates rates;

    MarketReport(JdbcClient db, StringRedisTemplate redis, ObjectMapper json, ExchangeRates rates) {
        this.db = db;
        this.redis = redis;
        this.json = json;
        this.rates = rates;
    }

    @GetMapping("/services")
    List<String> services() {
        return db.sql("SELECT DISTINCT service FROM observation ORDER BY service").query(String.class).list();
    }

    private static final String DATE_FILTER = "o.observed_at >= :start AND o.observed_at < :end";
    private static final String PERIOD = "o.service IN (:services) AND " + DATE_FILTER;

    static List<String> selectedServices(List<String> services, String left, String right) {
        if (services == null) {
            if (left == null || right == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Specify services or both left and right");
            }
            services = List.of(left, right);
        } else if (left != null || right != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Specify one service selection");
        }
        var unique = services.stream().distinct().toList();
        if (unique.isEmpty() || unique.size() > 50 || unique.stream().anyMatch(String::isBlank)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Specify 1 to 50 services");
        }
        return unique;
    }

    private Map<String, OffsetDateTime> dateParams(LocalDate from, LocalDate to) {
        if (from.isAfter(to) || to.isAfter(from.plusYears(1))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a period of up to one year");
        }
        return Map.of("start", from.atStartOfDay().atOffset(ZoneOffset.UTC),
                "end", to.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC));
    }

    private Map<String, ?> params(List<String> services, String left, String right, LocalDate from, LocalDate to) {
        Map<String, Object> filters = new HashMap<>(dateParams(from, to));
        filters.put("services", selectedServices(services, left, right));
        return filters;
    }

    @GetMapping("/models")
    List<String> models(@RequestParam(required = false) List<String> services,
                        @RequestParam(required = false) String left, @RequestParam(required = false) String right,
                        @RequestParam LocalDate from, @RequestParam LocalDate to) {
        boolean anyService = services == null && left == null && right == null;
        return db.sql("SELECT DISTINCT m.model FROM observation o JOIN observation_model m USING(task_id) WHERE "
                + (anyService ? DATE_FILTER : PERIOD) + " ORDER BY m.model")
                .params(anyService ? dateParams(from, to) : params(services, left, right, from, to))
                .query(String.class).list();
    }

    record CatalogueEntry(String service, String model) {}

    @GetMapping("/catalogue")
    List<CatalogueEntry> catalogue(@RequestParam LocalDate from, @RequestParam LocalDate to) {
        return db.sql("SELECT DISTINCT o.service, m.model FROM observation o JOIN observation_model m USING(task_id) WHERE "
                + DATE_FILTER + " ORDER BY o.service, m.model")
                .params(dateParams(from, to))
                .query((row, number) -> new CatalogueEntry(row.getString("service"), row.getString("model")))
                .list();
    }

    record Fee(UUID taskId, Instant observedAt, String service, String source, String item, String unit, String currency, BigDecimal amount) {}

    @GetMapping("/tariffs")
    List<Fee> tariffs(@RequestParam(required = false) List<String> services,
                        @RequestParam(required = false) String left, @RequestParam(required = false) String right, @RequestParam LocalDate from, @RequestParam LocalDate to) {
        return db.sql("SELECT o.task_id,o.observed_at,o.service,o.source,t.item,t.unit,t.currency,t.amount "
                + "FROM observation o JOIN observation_tariff t USING(task_id) WHERE " + PERIOD
                + " ORDER BY o.observed_at,o.task_id,t.item,t.unit").params(params(services,left,right,from,to))
                .query((r,n) -> new Fee(r.getObject(1,UUID.class),r.getObject(2,OffsetDateTime.class).toInstant(),
                        r.getString(3),r.getString(4),r.getString(5),r.getString(6),r.getString(7),r.getBigDecimal(8))).list();
    }

    record Point(UUID taskId, Instant observedAt, String service, String source, String model, String membership,
                 String currency, BigDecimal input, BigDecimal output) {}

    @GetMapping("/series")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Point> series(@RequestParam(required = false) List<String> services,
                        @RequestParam(required = false) String left, @RequestParam(required = false) String right, @RequestParam String model,
                              @RequestParam LocalDate from, @RequestParam LocalDate to) {
        var filters = params(services,left,right,from,to);
        String revision = db.sql("SELECT md5(coalesce(string_agg(o.task_id::text, ',' ORDER BY o.task_id), '')) FROM observation o WHERE "
                + PERIOD).params(filters).query(String.class).single();
        String key = "market:series:v1:" + revision + ":" + model;
        try {
            String cached = redis.opsForValue().get(key);
            if (cached != null) return json.readValue(cached, new TypeReference<List<Point>>() {});
        } catch (DataAccessException | tools.jackson.core.JacksonException ignored) {
            // PostgreSQL remains authoritative when the cache is offline or obsolete.
        }
        var result = db.sql("""
                SELECT o.task_id, o.observed_at, o.service, o.source, o.complete_catalog,
                       m.model, m.currency, m.price_per_million_tokens, m.output_price_per_million_tokens
                FROM observation o LEFT JOIN observation_model m ON m.task_id=o.task_id AND m.model=:model
                WHERE """ + " " + PERIOD + " ORDER BY o.observed_at, o.task_id")
                .params(filters).param("model", model).query((r,n) -> new Point(r.getObject(1,UUID.class),
                        r.getObject(2,OffsetDateTime.class).toInstant(),r.getString(3),r.getString(4),model,
                        r.getString(6) != null ? "present" : r.getBoolean(5) ? "absent" : "unknown",
                        r.getString(7),r.getBigDecimal(8),r.getBigDecimal(9))).list();
        try {
            redis.opsForValue().set(key,json.writeValueAsString(result),Duration.ofMinutes(10));
        } catch (DataAccessException ignored) { /* Cache is optional. */ }
        return result;
    }

    record Valuation(ExchangeRates.Quote quote, List<Point> rows) {}

    @GetMapping("/valued-series")
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public Valuation valued(@RequestParam(required = false) List<String> services,
                     @RequestParam(required = false) String left, @RequestParam(required = false) String right,@RequestParam String model,
                     @RequestParam LocalDate from,@RequestParam LocalDate to,@RequestParam String currency) {
        if (!List.of("RUB","USD").contains(currency)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unsupported currency");
        var quote=rates.quote(to);
        var raw=series(services,left,right,model,from,to);
        return new Valuation(quote,raw.stream().map(p->new Point(p.taskId,p.observedAt,p.service,p.source,p.model,
                p.membership,p.currency==null?null:currency,quote.convert(p.input,p.currency,currency),
                quote.convert(p.output,p.currency,currency))).toList());
    }

    @GetMapping(value="/series.csv", produces="text/csv;charset=UTF-8")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResponseEntity<String> csv(@RequestParam(required = false) List<String> services,
                        @RequestParam(required = false) String left, @RequestParam(required = false) String right, @RequestParam String model,
                                      @RequestParam LocalDate from, @RequestParam LocalDate to) {
        StringBuilder out = new StringBuilder("taskId,observedAt,service,source,model,membership,currency,inputPerMillion,outputPerMillion\r\n");
        for (Point p : series(services,left,right,model,from,to)) {
            out.append(java.util.stream.Stream.of(p.taskId,p.observedAt,p.service,p.source,p.model,p.membership,
                    p.currency,p.input,p.output).map(MarketReport::cell).collect(Collectors.joining(","))).append("\r\n");
        }
        return ResponseEntity.ok().header("Content-Disposition","attachment; filename=observations.csv").body(out.toString());
    }

    static String cell(Object value) {
        if (value == null) return "";
        String text = value.toString();
        if (value instanceof String && text.matches("(?s)^[=+@\\-\\t\\r].*")) text = "'" + text;
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }
}
