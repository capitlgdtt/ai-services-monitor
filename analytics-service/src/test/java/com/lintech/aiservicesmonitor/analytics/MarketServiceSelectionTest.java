package com.lintech.aiservicesmonitor.analytics;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class MarketServiceSelectionTest {
    @Test
    void acceptsMultipleServicesAndPreservesLegacySelection() {
        assertEquals(List.of("a", "b", "c"), MarketReport.selectedServices(List.of("a", "b", "c", "a"), null, null));
        assertEquals(List.of("a", "b"), MarketReport.selectedServices(null, "a", "b"));
    }

    @Test
    void rejectsMixedIncompleteAndOutOfBoundsSelection() {
        assertThrows(ResponseStatusException.class, () -> MarketReport.selectedServices(List.of("a"), "b", "c"));
        assertThrows(ResponseStatusException.class, () -> MarketReport.selectedServices(null, "a", null));
        assertThrows(ResponseStatusException.class, () -> MarketReport.selectedServices(List.of(""), null, null));
        var oversized = IntStream.range(0, 51).mapToObj(Integer::toString).toList();
        assertThrows(ResponseStatusException.class, () -> MarketReport.selectedServices(oversized, null, null));
    }
}
