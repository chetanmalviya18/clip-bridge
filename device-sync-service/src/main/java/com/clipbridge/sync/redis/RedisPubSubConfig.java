package com.clipbridge.sync.redis;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/**
 * Registers Redis Pub/Sub subscription for user:clips:* updates.
 */
@Configuration
@ConditionalOnProperty(name = "clipbridge.redis.pubsub.enabled", havingValue = "true", matchIfMissing = true)
public class RedisPubSubConfig {

    @Bean
    public RedisMessageListenerContainer redisMessageListenerContainer(
            RedisConnectionFactory connectionFactory,
            RedisClipUpdateSubscriber clipUpdateSubscriber
    ) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(clipUpdateSubscriber, new PatternTopic("user:clips:*"));
        return container;
    }
}
