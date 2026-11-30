package com.commerce.coupon.usage.infra.kafka

import com.commerce.coupon.usage.application.UsageResultPublisher
import com.commerce.coupon.usage.application.dto.PublishUsageResultCommand
import com.commerce.coupon.usage.infra.kafka.dto.UsageResultMessage
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import java.util.concurrent.TimeUnit

const val USAGE_RESULTS_TOPIC = "coupon-usage-results"

@Component
class KafkaUsageResultPublisher(
    private val kafkaTemplate: KafkaTemplate<String, String>,
    private val objectMapper: ObjectMapper,
) : UsageResultPublisher {
    override fun publish(command: PublishUsageResultCommand) {
        val key = command.orderId.toString()
        val body = objectMapper.writeValueAsString(UsageResultMessage.from(command))
        kafkaTemplate.send(USAGE_RESULTS_TOPIC, key, body).get(BROKER_ACK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    }

    companion object {
        private const val BROKER_ACK_TIMEOUT_SECONDS = 3L
    }
}
