package com.lintech.aiservicesmonitor.processing;

import com.lintech.aiservicesmonitor.shared.ObservationTask.ModelPrice;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class PriceNormalizerTest {
    @Test
    void normalizesModelCurrencyAndTokenBasis() {
        var price = PriceNormalizer.normalize(new ModelPrice(" Text-Small ", " usd ",
                new BigDecimal("0.25"), 1000));
        assertEquals("text-small", price.model());
        assertEquals("USD", price.currency());
        assertEquals(new BigDecimal("250.00000000"), price.pricePerMillionTokens());
    }

    @Test
    void roundsToStorageScale() {
        var price = PriceNormalizer.normalize(new ModelPrice("text", "USD", BigDecimal.ONE, 3));
        assertEquals(new BigDecimal("333333.33333333"), price.pricePerMillionTokens());
    }

    @Test
    void rejectsInvalidPrice() {
        assertThrows(IllegalArgumentException.class,
                () -> PriceNormalizer.normalize(new ModelPrice("text", "USD", BigDecimal.ONE, 0)));
        assertThrows(IllegalArgumentException.class,
                () -> PriceNormalizer.normalize(new ModelPrice("text", "USD", BigDecimal.ONE.negate(), 1000)));
    }
}
