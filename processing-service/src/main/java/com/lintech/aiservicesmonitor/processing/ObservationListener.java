package com.lintech.aiservicesmonitor.processing;

import tools.jackson.databind.ObjectMapper;
import com.lintech.aiservicesmonitor.shared.ObservationTask;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
class ObservationListener {
    private final ObjectMapper json;
    private final ObservationStore store;

    ObservationListener(ObjectMapper json, ObservationStore store) {
        this.json = json;
        this.store = store;
    }

    @KafkaListener(topics = ObservationTask.TOPIC)
    void receive(String payload) {
        try {
            store.save(json.readValue(payload, ObservationTask.class));
        } catch (tools.jackson.core.JacksonException ex) {
            throw new IllegalArgumentException("Invalid observation task", ex);
        }
    }
}
