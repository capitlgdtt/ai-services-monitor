package com.lintech.aiservicesmonitor.ingestion;

import com.lintech.aiservicesmonitor.shared.ObservationTask.ModelPrice;
import com.lintech.aiservicesmonitor.shared.ObservationTask.Tariff;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

record PriceCatalog(List<ModelPrice> prices, int unpriced, List<Tariff> tariffs) {
    PriceCatalog(List<ModelPrice> prices, int unpriced) { this(prices, unpriced, List.of()); }

    static PriceCatalog openRouter(ObjectMapper json, String body) {
        var rows = json.readTree(body).path("data");
        var tariffs = new ArrayList<Tariff>();
        for (var row : rows) {
            var price = fixedPrice(row.path("pricing").path("request"));
            if (price != null && price.signum() > 0) tariffs.add(new Tariff(
                    row.path("id").asString(), "request", "USD", price));
        }
        var catalog = parseRows(rows, row -> new ModelPrice(
                row.path("id").asString(""), "USD", fixedPrice(row.path("pricing").path("prompt")), 1,
                fixedPrice(row.path("pricing").path("completion")), row.path("description").asString(null)));
        return new PriceCatalog(catalog.prices(), catalog.unpriced(), List.copyOf(tariffs));
    }

    static PriceCatalog deepInfra(ObjectMapper json, String body, java.time.Instant now) {
        var tariffs = new ArrayList<Tariff>();
        var catalog = parseRows(json.readTree(body), row -> {
            var deprecated = row.path("deprecated");
            if (row.path("private").asBoolean(false) || (!deprecated.isNull() && !deprecated.isMissingNode()
                    && deprecated.asLong() <= now.getEpochSecond())) return null;
            var pricing = row.path("pricing");
            String kind = pricing.path("type").asString("");
            boolean tokens = kind.equals("tokens") || kind.equals("input_tokens");
            if (kind.equals("image_units")) {
                for (var rate : java.util.Map.of("image_unit","cents_per_image_unit","default_generation","default_price_cents").entrySet()) {
                    var amount = dollars(pricing.path(rate.getValue()));
                    if (amount != null) tariffs.add(new Tariff(
                            row.path("model_name").asString(), rate.getKey(), "USD", amount));
                }
            }
            String modality = row.path("type").asString("");
            if (modality.equals("automatic-speech-recognition") && kind.equals("input_length")) {
                addAudioRate(tariffs, row, pricing, "cents_per_input_sec", "audio_input_minute");
            }
            if (modality.equals("text-to-music") && kind.equals("output_length")) {
                addAudioRate(tariffs, row, pricing, "cents_per_output_sec", "audio_output_minute");
            }
            return new ModelPrice(row.path("model_name").asString(""), "USD",
                    tokens ? dollars(pricing.path("cents_per_input_token")) : null, 1,
                    tokens ? dollars(pricing.path("cents_per_output_token")) : null, row.path("description").asString(null));
        });
        return new PriceCatalog(catalog.prices(), catalog.unpriced(), List.copyOf(tariffs));
    }

    private static void addAudioRate(List<Tariff> tariffs, JsonNode row, JsonNode pricing,
                                     String priceField, String unit) {
        BigDecimal perSecond = dollars(pricing.path(priceField));
        if (perSecond != null) {
            tariffs.add(new Tariff(row.path("model_name").asString(), unit, "USD",
                    perSecond.multiply(BigDecimal.valueOf(60))));
        }
    }

    static PriceCatalog directory(JsonNode provider) {
        JsonNode models = provider.path("models");
        if (!models.isObject() || models.isEmpty()) throw new IllegalArgumentException("Empty provider directory");
        var prices = new ArrayList<ModelPrice>();
        var seen = new HashSet<String>();
        for (var model : models) {
            var id = model.path("id").asString("").strip().toLowerCase(Locale.ROOT);
            if (id.isBlank() || !seen.add(id)) throw new IllegalArgumentException("Invalid directory model ID");
            var cost = model.path("cost");
            prices.add(new ModelPrice(id, "USD", fixedPrice(cost.path("input")), 1000000,
                    fixedPrice(cost.path("output")), model.path("description").asString(null)));
        }
        return new PriceCatalog(prices, (int)prices.stream().filter(p -> p.amount()==null).count());
    }

    static PriceCatalog veselo(String html) {
        var table = org.jsoup.Jsoup.parse(html).select("table").stream()
                .filter(t -> t.select("caption").text().contains("1 млн токенов")).findFirst().orElseThrow();
        var columns = table.select("th").eachText();
        int input = columns.indexOf("Вход"), output = columns.indexOf("Выход");
        if (input < 0 || output < 0) throw new IllegalArgumentException("Unknown ruble price columns");
        var prices = new ArrayList<ModelPrice>();
        for (var row : table.select("tr:has(td)")) {
            var cells = row.select("td");
            var link = cells.getFirst().selectFirst("a[href^=/models/]");
            if (link == null) throw new IllegalArgumentException("Missing model link");
            prices.add(new ModelPrice(link.attr("href").substring("/models/".length()), "RUB",
                    rubles(cells.get(input).text()), 1000000, rubles(cells.get(output).text()),
                    table.select("caption").text() + " · " + link.text()));
        }
        if (prices.isEmpty()) throw new IllegalArgumentException("Empty ruble price table");
        return new PriceCatalog(prices,(int)prices.stream().filter(p -> p.amount()==null).count());
    }

    private static BigDecimal rubles(String text) {
        if (text.equals("—")) return null;
        if (!text.endsWith("₽")) throw new IllegalArgumentException("Missing ruble unit");
        return new BigDecimal(text.replace("₽","").replace(" ","").replace("\u00a0","").replace(',','.'));
    }

    static PriceCatalog subscription(String html) {
        var card = org.jsoup.Jsoup.parse(html).select("article").stream()
                .filter(e -> "PRO Account".equals(e.select("h3").text())).findFirst().orElseThrow();
        var matcher = java.util.regex.Pattern.compile("\\$([0-9]+(?:\\.[0-9]+)?)\\s*/month").matcher(card.text());
        if (!matcher.find()) throw new IllegalArgumentException("Monthly PRO rate not found");
        return new PriceCatalog(List.of(), 0, List.of(new Tariff(
                "PRO Account", "month", "USD", new BigDecimal(matcher.group(1)))));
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
