package com.daon.commerce.order.outbox.infra.kafka

import com.daon.commerce.order.outbox.application.port.EventPublishPort
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.stereotype.Component
import java.util.concurrent.CompletableFuture

const val ORDER_EVENTS_TOPIC = "order-events"

@Component
class KafkaEventPublisher(private val kafkaTemplate: KafkaTemplate<String, String>) : EventPublishPort {
    override fun publish(
        key: String,
        value: String,
    ): CompletableFuture<*> {
        return kafkaTemplate.send(ORDER_EVENTS_TOPIC, key, value)
    }
}
