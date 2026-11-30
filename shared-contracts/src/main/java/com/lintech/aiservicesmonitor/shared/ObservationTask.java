package com.lintech.aiservicesmonitor.shared;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ObservationTask(UUID taskId, String service, Instant observedAt, String source,
                              List<ModelPrice> models, Boolean completeCatalog) {
    public ObservationTask(UUID taskId, String service, Instant observedAt, String source, List<ModelPrice> models) {
        this(taskId, service, observedAt, source, models, null);
    }

    public static final String TOPIC = "monitor.observation-tasks.v1";
    public static final String FIXTURE_SOURCE = "fixture";

    public record ModelPrice(String model, String currency, BigDecimal amount, long tokens, BigDecimal outputAmount) {
        public ModelPrice(String model, String currency, BigDecimal amount, long tokens) {
            this(model, currency, amount, tokens, null);
        }
    }
}
