package com.lintech.aiservicesmonitor.processing;

import com.lintech.aiservicesmonitor.shared.ObservationTask;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.context.annotation.*;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.*;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
class FailedTasks {
    private static final String TOPIC = ObservationTask.TOPIC + ".failed";

    @Bean
    NewTopic failedTopic() {
        return TopicBuilder.name(TOPIC).partitions(1).replicas(1).build();
    }

    @Bean
    DefaultErrorHandler failedTaskHandler(KafkaTemplate<String,String> kafka) {
        var recovery = new DeadLetterPublishingRecoverer(kafka,(record,error) -> new TopicPartition(TOPIC,0));
        recovery.setFailIfSendResultIsError(true);
        return new DefaultErrorHandler(recovery, new FixedBackOff(1500, 3));
    }
}
