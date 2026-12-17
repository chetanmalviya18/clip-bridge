package com.clipbridge.sync.kafka;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/**
 * Declares Kafka KRaft topics used by device-sync-service.
 */
@Configuration
public class KafkaTopicConfig {

    public static final String CLIP_EVENTS_TOPIC = "clip.events";

    @Bean
    public NewTopic clipEventsTopic() {
        return TopicBuilder.name(CLIP_EVENTS_TOPIC)
                .partitions(1)
                .replicas(1)
                .build();
    }
}
