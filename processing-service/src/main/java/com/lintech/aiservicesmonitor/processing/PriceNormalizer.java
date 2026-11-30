package com.lintech.aiservicesmonitor.processing;

import com.lintech.aiservicesmonitor.shared.ObservationTask.ModelPrice;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.Locale;

final class PriceNormalizer {
    private PriceNormalizer() {}

    static NormalizedPrice normalize(ModelPrice price) {
        if (price.tokens() <= 0) {
            throw new IllegalArgumentException("Expected positive token count and nonnegative amount");
        }
        String model = price.model().strip().toLowerCase(Locale.ROOT);
        if (model.isEmpty()) {
            throw new IllegalArgumentException("Model identifier is required");
        }
        String currency = Currency.getInstance(price.currency().strip().toUpperCase(Locale.ROOT))
                .getCurrencyCode();
        return new NormalizedPrice(model, currency, perMillion(price.amount(), price.tokens()),
                perMillion(price.outputAmount(), price.tokens()));
    }

    private static BigDecimal perMillion(BigDecimal amount, long tokens) {
        if (amount == null) return null;
        if (amount.signum() < 0) throw new IllegalArgumentException("Negative amount");
        return amount.movePointRight(6)
                .divide(BigDecimal.valueOf(tokens), 8, RoundingMode.HALF_UP);
    }

    record NormalizedPrice(String model, String currency, BigDecimal pricePerMillionTokens, BigDecimal outputPricePerMillionTokens) {}
}
