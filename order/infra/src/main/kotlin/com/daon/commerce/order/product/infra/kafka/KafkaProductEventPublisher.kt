package com.daon.commerce.order.product.infra.kafka

import com.daon.commerce.order.outbox.application.port.MessageSignerPort
import com.daon.commerce.order.product.application.port.ProductEventPublishPort
import org.apache.kafka.clients.producer.ProducerRecord
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.stereotype.Component
import java.util.concurrent.CompletableFuture

const val PRODUCT_EVENTS_TOPIC = "product-events"

@Component
class KafkaProductEventPublisher(
    private val kafkaTemplate: KafkaTemplate<String, String>,
    private val messageSignerPort: MessageSignerPort,
) : ProductEventPublishPort {
    override fun publish(
        key: String,
        value: String,
    ): CompletableFuture<*> {
        val signature = messageSignerPort.sign(
            topic = PRODUCT_EVENTS_TOPIC,
            key = key,
            value = value,
        )
        val record = ProducerRecord(PRODUCT_EVENTS_TOPIC, key, value)
        record.headers().add(MessageSignerPort.SIGNATURE_HEADER, signature.toByteArray(Charsets.UTF_8))
        return kafkaTemplate.send(record)
    }
}
