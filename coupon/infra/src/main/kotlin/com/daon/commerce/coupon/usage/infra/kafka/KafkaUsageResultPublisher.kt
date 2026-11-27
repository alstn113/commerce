package com.daon.commerce.coupon.usage.infra.kafka

import com.daon.commerce.coupon.usage.application.dto.PublishUsageResultCommand
import com.daon.commerce.coupon.usage.application.port.MessageSigner
import com.daon.commerce.coupon.usage.application.port.UsageResultPublisher
import com.daon.commerce.coupon.usage.infra.kafka.dto.UsageResultMessage
import org.apache.kafka.clients.producer.ProducerRecord
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import java.util.concurrent.TimeUnit

const val USAGE_RESULTS_TOPIC = "coupon-usage-results"

@Component
class KafkaUsageResultPublisher(
    private val kafkaTemplate: KafkaTemplate<String, String>,
    private val objectMapper: ObjectMapper,
    private val messageSigner: MessageSigner,
) : UsageResultPublisher {
    override fun publish(command: PublishUsageResultCommand) {
        val key = command.orderId.toString()
        val body = objectMapper.writeValueAsString(UsageResultMessage.from(command))
        val signature = messageSigner.sign(topic = USAGE_RESULTS_TOPIC, key = key, value = body)
        val record = ProducerRecord(USAGE_RESULTS_TOPIC, key, body)
        record.headers().add(MessageSigner.SIGNATURE_HEADER, signature.toByteArray(Charsets.UTF_8))
        kafkaTemplate.send(record).get(BROKER_ACK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    }

    companion object {
        private const val BROKER_ACK_TIMEOUT_SECONDS = 3L
    }
}
