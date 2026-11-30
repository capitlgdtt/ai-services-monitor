package com.lintech.aiservicesmonitor.ingestion;

import com.lintech.aiservicesmonitor.shared.ObservationTask.ModelPrice;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

record PriceCatalog(List<ModelPrice> prices, int unpriced) {
    static PriceCatalog openRouter(ObjectMapper json, String body) {
        return parseRows(json.readTree(body).path("data"), row -> new ModelPrice(
                row.path("id").asString(""), "USD", fixedPrice(row.path("pricing").path("prompt")), 1,
                fixedPrice(row.path("pricing").path("completion"))));
    }

    static PriceCatalog deepInfra(ObjectMapper json, String body, java.time.Instant now) {
        return parseRows(json.readTree(body), row -> {
            var deprecated = row.path("deprecated");
            if (row.path("private").asBoolean(false) || (!deprecated.isNull() && !deprecated.isMissingNode()
                    && deprecated.asLong() <= now.getEpochSecond())) return null;
            var pricing = row.path("pricing");
            boolean tokens = "tokens".equals(pricing.path("type").asString(""));
            return new ModelPrice(row.path("model_name").asString(""), "USD",
                    tokens ? dollars(pricing.path("cents_per_input_token")) : null, 1,
                    tokens ? dollars(pricing.path("cents_per_output_token")) : null);
        });
    }

    private static BigDecimal dollars(JsonNode field) {
        if (field.isMissingNode() || field.isNull()) return null;
        var cents = new BigDecimal(field.asString());
        if (cents.signum() < 0) throw new IllegalArgumentException("Unexpected negative price");
        return cents.movePointLeft(2);
    }

    private static PriceCatalog parseRows(JsonNode rows, java.util.function.Function<JsonNode, ModelPrice> parser) {
        if (!rows.isArray() || rows.isEmpty()) {
            throw new IllegalArgumentException("Missing or empty model list");
        }
        var seen = new HashSet<String>();
        var prices = new ArrayList<ModelPrice>();
        int unpriced = 0;
        for (JsonNode row : rows) {
            var price = parser.apply(row);
            if (price == null) continue;
            String id = price.model().strip().toLowerCase(Locale.ROOT);
            if (id.isBlank() || !seen.add(id)) {
                throw new IllegalArgumentException("Missing or duplicate model ID");
            }
            if (price.amount() == null) unpriced++;
            prices.add(price);
        }
        if (prices.isEmpty()) throw new IllegalArgumentException("No active models in response");
        return new PriceCatalog(List.copyOf(prices), unpriced);
    }

    private static BigDecimal fixedPrice(JsonNode field) {
        if (field.isMissingNode() || field.isNull()) return null;
        var price = new BigDecimal(field.asString());
        if (price.compareTo(BigDecimal.ONE.negate()) == 0) return null;
        if (price.signum() < 0) throw new IllegalArgumentException("Unexpected negative price");
        return price;
    }
}
