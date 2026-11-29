package com.daon.commerce.order.product.infra.kafka

import com.daon.commerce.order.outbox.application.MessageSigner
import com.daon.commerce.order.product.application.ProductEventPublisher
import org.apache.kafka.clients.producer.ProducerRecord
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.stereotype.Component
import java.util.concurrent.CompletableFuture

const val PRODUCT_EVENTS_TOPIC = "product-events"

@Component
class KafkaProductEventPublisher(
    private val kafkaTemplate: KafkaTemplate<String, String>,
    private val messageSigner: MessageSigner,
) : ProductEventPublisher {
    override fun publish(key: String, value: String): CompletableFuture<*> {
        val signature = messageSigner.sign(
            topic = PRODUCT_EVENTS_TOPIC,
            key = key,
            value = value,
        )
        val record = ProducerRecord(PRODUCT_EVENTS_TOPIC, key, value)
        record.headers().add(MessageSigner.SIGNATURE_HEADER, signature.toByteArray(Charsets.UTF_8))
        return kafkaTemplate.send(record)
    }
}
