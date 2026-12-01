package com.lintech.aiservicesmonitor.ingestion;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Component
@EnableScheduling
class CollectionSchedule {
    private static final Logger log = LoggerFactory.getLogger(CollectionSchedule.class);
    private final CatalogTasks tasks;
    private final MeterRegistry metrics;
    private final Map<String,Long> lastPublished = new ConcurrentHashMap<>();

    CollectionSchedule(CatalogTasks tasks, MeterRegistry metrics) {
        this.tasks = tasks;
        this.metrics = metrics;
        for (String name : List.of("openrouter","deepinfra","models-dev","huggingface","veselo")) {
            lastPublished.put(name,0L);
            metrics.gauge("monitor.collection.last.published.seconds", List.of(io.micrometer.core.instrument.Tag.of("source",name)),
                    lastPublished, values -> values.get(name));
        }
    }

    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    void onStartup() {
        if (onStartup) collect();
    }

    @org.springframework.beans.factory.annotation.Value("${monitor.collection.on-startup:false}")
    private boolean onStartup;

    @Scheduled(cron="${monitor.collection.cron:-}", zone="UTC")
    void collect() {
        run("openrouter", () -> tasks.collectOpenRouter(UUID.randomUUID()));
        run("veselo", () -> tasks.rublePrices(UUID.randomUUID()));
        run("deepinfra", () -> tasks.collectDeepInfra(UUID.randomUUID()));
        run("models-dev", () -> tasks.directory(UUID.randomUUID()));
        run("huggingface", () -> tasks.subscription(UUID.randomUUID()));
    }

    private void run(String name, Runnable action) {
        try {
            action.run();
            lastPublished.put(name, Instant.now().getEpochSecond());
            metrics.counter("monitor.collection.runs","source",name,"result","published").increment();
        } catch (RuntimeException e) {
            metrics.counter("monitor.collection.runs","source",name,"result","failed").increment();
            log.warn("Scheduled collection failed for {}",name,e);
        }
    }
}
