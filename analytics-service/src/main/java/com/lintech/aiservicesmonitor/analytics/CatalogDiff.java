package com.lintech.aiservicesmonitor.analytics;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.lintech.aiservicesmonitor.analytics.HistoryController.Model;
import com.lintech.aiservicesmonitor.analytics.HistoryController.Observation;

final class CatalogDiff {
    record Change(String model, String kind, String direction, Model before, Model after) {}

    static List<Change> compare(Observation from, Observation to) {
        Map<String, Model> previous = index(from);
        Map<String, Model> current = index(to);
        var names = new TreeSet<>(previous.keySet());
        names.addAll(current.keySet());
        var changes = new ArrayList<Change>();
        for (String name : names) {
            Model before = previous.get(name);
            Model after = current.get(name);
            if (before == null) {
                changes.add(new Change(name, from.completeCatalog() ? "added" : "firstObserved", null, null, after));
            } else if (after == null) {
                changes.add(new Change(name, to.completeCatalog() ? "removed" : "notObserved", null, before, null));
            } else {
                comparePrice(changes, "input", before, after, before.pricePerMillionTokens(), after.pricePerMillionTokens());
                // Older observations captured only input prices.
                if ((from.completeCatalog() || before.outputPricePerMillionTokens() != null)
                        && (to.completeCatalog() || after.outputPricePerMillionTokens() != null)) {
                    comparePrice(changes, "output", before, after, before.outputPricePerMillionTokens(), after.outputPricePerMillionTokens());
                }
            }
        }
        return changes;
    }

    private static Map<String, Model> index(Observation snapshot) {
        return snapshot.models().stream().collect(Collectors.toMap(Model::model, Function.identity()));
    }

    private static void comparePrice(List<Change> changes, String direction, Model before, Model after,
                                     BigDecimal oldPrice, BigDecimal newPrice) {
        if (oldPrice == null && newPrice == null) return;
        if (oldPrice != null && newPrice != null && oldPrice.compareTo(newPrice) == 0
                && before.currency().equals(after.currency())) return;
        String kind = "priceChanged";
        if (oldPrice == null) kind = "priceAvailable";
        if (newPrice == null) kind = "priceUnavailable";
        changes.add(new Change(after.model(), kind, direction, before, after));
    }
}
