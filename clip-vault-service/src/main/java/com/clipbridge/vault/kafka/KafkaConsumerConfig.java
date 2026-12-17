package com.clipbridge.vault.kafka;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Configures Kafka consumer resilience so malformed or poison-pill messages retry briefly and skip.
 */
@Configuration
@Slf4j
public class KafkaConsumerConfig {

    @Bean
    public DefaultErrorHandler kafkaErrorHandler() {
        return new DefaultErrorHandler(
                (record, ex) -> log.error(
                        "Skipping Kafka record after retries topic={} partition={} offset={}",
                        record.topic(),
                        record.partition(),
                        record.offset(),
                        ex
                ),
                new FixedBackOff(1000L, 2L)
        );
    }
}
