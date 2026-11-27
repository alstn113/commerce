package com.daon.commerce.order.config

import com.daon.commerce.order.product.infra.kafka.PRODUCT_EVENTS_TOPIC
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder

@Configuration
class ProductEventsKafkaConfig {
    @Bean
    fun productEventsTopic(): NewTopic {
        return TopicBuilder
            .name(PRODUCT_EVENTS_TOPIC)
            .partitions(PRODUCT_EVENTS_PARTITIONS)
            .replicas(1)
            .build()
    }

    companion object {
        const val PRODUCT_EVENTS_PARTITIONS = 3
    }
}
