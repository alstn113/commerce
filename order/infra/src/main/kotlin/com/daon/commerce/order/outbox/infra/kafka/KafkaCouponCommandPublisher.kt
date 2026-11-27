package com.daon.commerce.order.outbox.infra.kafka

import com.daon.commerce.order.outbox.application.port.CouponCommandPublishPort
import com.daon.commerce.order.outbox.application.port.MessageSignerPort
import com.daon.commerce.order.outbox.domain.CouponCommand
import com.daon.commerce.order.outbox.infra.kafka.dto.UsageCommandMessage
import org.apache.kafka.clients.producer.ProducerRecord
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import java.util.concurrent.TimeUnit

const val USAGE_COMMANDS_TOPIC = "coupon-usage-commands"

@Component
class KafkaCouponCommandPublisher(
    private val kafkaTemplate: KafkaTemplate<String, String>,
    private val objectMapper: ObjectMapper,
    private val messageSignerPort: MessageSignerPort,
) : CouponCommandPublishPort {
    override fun publish(
        commandId: Long,
        orderId: Long,
        usageId: String,
        command: CouponCommand,
    ) {
        val key = orderId.toString()
        val body = objectMapper.writeValueAsString(
            UsageCommandMessage.from(
                commandId = commandId,
                orderId = orderId,
                usageId = usageId,
                command = command,
            ),
        )
        val signature = messageSignerPort.sign(topic = USAGE_COMMANDS_TOPIC, key = key, value = body)
        val record = ProducerRecord(USAGE_COMMANDS_TOPIC, key, body)
        record.headers().add(MessageSignerPort.SIGNATURE_HEADER, signature.toByteArray(Charsets.UTF_8))
        kafkaTemplate.send(record).get(BROKER_ACK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    }

    companion object {
        private const val BROKER_ACK_TIMEOUT_SECONDS = 3L
    }
}
