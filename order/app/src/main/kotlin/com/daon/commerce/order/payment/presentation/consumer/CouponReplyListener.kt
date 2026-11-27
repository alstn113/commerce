package com.daon.commerce.order.payment.presentation.consumer

import com.daon.commerce.order.config.UsageKafkaConfig
import com.daon.commerce.order.config.WorkerOnly
import com.daon.commerce.order.outbox.application.port.MessageSignerPort
import com.daon.commerce.order.payment.application.ReceiveCouponReplyService
import com.daon.commerce.order.payment.presentation.consumer.dto.UsageResultMessage
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.support.Acknowledgment
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import java.security.MessageDigest

@Component
@WorkerOnly
class CouponReplyListener(
    private val receiveCouponReplyService: ReceiveCouponReplyService,
    private val messageSignerPort: MessageSignerPort,
    private val objectMapper: ObjectMapper,
) {
    @KafkaListener(
        topics = [UsageKafkaConfig.USAGE_RESULTS_TOPIC],
        groupId = UsageKafkaConfig.USAGE_RESULTS_GROUP,
        concurrency = "3",
    )
    fun on(
        record: ConsumerRecord<String, String>,
        acknowledgment: Acknowledgment,
    ) {
        verifySignature(record)
        val message = objectMapper.readValue(record.value(), UsageResultMessage::class.java)
        receiveCouponReplyService(message.toCommand())
        acknowledgment.acknowledge()
    }

    private fun verifySignature(record: ConsumerRecord<String, String>) {
        val key = requireNotNull(record.key()) { "usage result has no key" }
        val body = requireNotNull(record.value()) { "usage result has no body" }
        val presented = record.headers().lastHeader(MessageSignerPort.SIGNATURE_HEADER)?.value()
        val expected = messageSignerPort.sign(topic = record.topic(), key = key, value = body)
        require(presented != null && MessageDigest.isEqual(expected.toByteArray(Charsets.UTF_8), presented)) {
            "usage result signature is missing or wrong"
        }
    }
}
