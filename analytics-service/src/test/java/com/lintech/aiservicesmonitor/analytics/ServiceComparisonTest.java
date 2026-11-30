package com.lintech.aiservicesmonitor.analytics;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import com.lintech.aiservicesmonitor.analytics.HistoryController.Model;
import com.lintech.aiservicesmonitor.analytics.HistoryController.Observation;

import static org.junit.jupiter.api.Assertions.*;

class ServiceComparisonTest {
    @Test
    void requiresMatchingIdsCurrenciesAndAtLeastOneSharedPriceDirection() {
        var free = new Model("org/free", "USD", BigDecimal.ZERO, null);
        var paid = new Model("org/free", "USD", BigDecimal.ONE, null);
        var first = snapshot(free, new Model("a/common", "USD", BigDecimal.ONE, null),
                new Model("currency", "EUR", BigDecimal.ONE, null),
                new Model("directions", "USD", null, BigDecimal.ONE));
        var second = snapshot(paid, new Model("b/common", "USD", BigDecimal.ONE, null),
                new Model("currency", "USD", BigDecimal.ONE, null),
                new Model("directions", "USD", BigDecimal.ONE, null));
        var result = HistoryController.compare("one", first, "two", second);
        assertEquals(first.taskId(), result.left().taskId());
        assertEquals(second.taskId(), result.right().taskId());
        assertEquals(List.of(new HistoryController.PricePair(free, paid)), result.models());
    }

    private Observation snapshot(Model... models) {
        return new Observation(UUID.randomUUID(), Instant.EPOCH, "fixture", true, List.of(models));
    }
}
