package com.lintech.aiservicesmonitor.ingestion;

import com.lintech.aiservicesmonitor.shared.ObservationTask.ModelPrice;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

record OpenRouterCatalog(List<ModelPrice> prices, int unpriced) {
    static OpenRouterCatalog parse(ObjectMapper json, String body) {
        JsonNode rows = json.readTree(body).path("data");
        if (!rows.isArray() || rows.isEmpty()) {
            throw new IllegalArgumentException("Missing or empty model list");
        }
        var seen = new HashSet<String>();
        var prices = new ArrayList<ModelPrice>();
        int unpriced = 0;
        for (JsonNode row : rows) {
            String id = row.path("id").asString("").strip().toLowerCase(Locale.ROOT);
            if (id.isBlank() || !seen.add(id)) {
                throw new IllegalArgumentException("Missing or duplicate model ID");
            }
            var field = row.path("pricing").path("prompt");
            if (field.isMissingNode() || field.isNull()) {
                unpriced++;
                continue;
            }
            var price = new BigDecimal(field.asString());
            if (price.compareTo(BigDecimal.ONE.negate()) == 0) {
                unpriced++;
                continue;
            }
            if (price.signum() < 0) {
                throw new IllegalArgumentException("Unexpected negative prompt price");
            }
            prices.add(new ModelPrice(id, "USD", price, 1));
        }
        if (prices.isEmpty()) {
            throw new IllegalArgumentException("No published prompt prices in response");
        }
        return new OpenRouterCatalog(List.copyOf(prices), unpriced);
    }
}
