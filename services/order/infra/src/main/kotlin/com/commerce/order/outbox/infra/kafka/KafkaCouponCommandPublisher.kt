package com.commerce.order.outbox.infra.kafka

import com.commerce.order.outbox.application.CouponCommandPublisher
import com.commerce.order.outbox.domain.CouponCommand
import com.commerce.order.outbox.infra.kafka.dto.UsageCommandMessage
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import java.util.concurrent.TimeUnit

const val USAGE_COMMANDS_TOPIC = "coupon-usage-commands"

@Component
class KafkaCouponCommandPublisher(
    private val kafkaTemplate: KafkaTemplate<String, String>,
    private val objectMapper: ObjectMapper,
) : CouponCommandPublisher {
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
        kafkaTemplate.send(USAGE_COMMANDS_TOPIC, key, body).get(BROKER_ACK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    }

    companion object {
        private const val BROKER_ACK_TIMEOUT_SECONDS = 3L
    }
}
