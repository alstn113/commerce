package com.commerce.order.product.infra.kafka

import com.commerce.order.product.application.ProductEventPublisher
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.stereotype.Component
import java.util.concurrent.CompletableFuture

const val PRODUCT_EVENTS_TOPIC = "product-events"

@Component
class KafkaProductEventPublisher(private val kafkaTemplate: KafkaTemplate<String, String>) : ProductEventPublisher {
    override fun publish(key: String, value: String): CompletableFuture<*> {
        return kafkaTemplate.send(PRODUCT_EVENTS_TOPIC, key, value)
    }
}
