package com.lintech.aiservicesmonitor.ingestion;

import com.lintech.aiservicesmonitor.shared.ObservationTask;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Component
class TaskPublisher {
    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper json;

    TaskPublisher(KafkaTemplate<String, String> kafka, ObjectMapper json) {
        this.kafka = kafka;
        this.json = json;
    }

    @Bean
    NewTopic observationTasksTopic() {
        return TopicBuilder.name(ObservationTask.TOPIC).partitions(1).replicas(1).build();
    }

    void publish(ObservationTask task) {
        try {
            kafka.send(ObservationTask.TOPIC, task.service(), json.writeValueAsString(task)).get(12, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw unavailable(ex);
        } catch (ExecutionException | TimeoutException | org.springframework.kafka.KafkaException |
                 org.apache.kafka.common.KafkaException ex) {
            throw unavailable(ex);
        }
    }

    private ResponseStatusException unavailable(Exception cause) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Kafka did not confirm publication", cause);
    }
}
