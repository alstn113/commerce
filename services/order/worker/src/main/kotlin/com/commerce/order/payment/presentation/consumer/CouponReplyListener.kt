package com.commerce.order.payment.presentation.consumer

import com.commerce.order.payment.application.ReceiveCouponReplyService
import com.commerce.order.payment.presentation.consumer.dto.UsageResultMessage
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.support.Acknowledgment
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper

@Component
class CouponReplyListener(
    private val receiveCouponReplyService: ReceiveCouponReplyService,
    private val objectMapper: ObjectMapper,
) {
    @KafkaListener(
        topics = [USAGE_RESULTS_TOPIC],
        groupId = USAGE_RESULTS_GROUP,
        concurrency = "3",
    )
    fun on(record: ConsumerRecord<String, String>, acknowledgment: Acknowledgment) {
        val message = objectMapper.readValue(record.value(), UsageResultMessage::class.java)
        receiveCouponReplyService(message.toCommand())
        acknowledgment.acknowledge()
    }

    companion object {
        const val USAGE_RESULTS_TOPIC = "coupon-usage-results"
        const val USAGE_RESULTS_GROUP = "order-coupon-results"
    }
}
