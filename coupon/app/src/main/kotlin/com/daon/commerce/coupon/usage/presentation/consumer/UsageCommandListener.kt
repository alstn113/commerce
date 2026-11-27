package com.daon.commerce.coupon.usage.presentation.consumer

import com.daon.commerce.coupon.config.UsageKafkaConfig
import com.daon.commerce.coupon.config.WorkerOnly
import com.daon.commerce.coupon.usage.application.ConfirmUsageService
import com.daon.commerce.coupon.usage.application.ReleaseUsageService
import com.daon.commerce.coupon.usage.application.RestoreUsageService
import com.daon.commerce.coupon.usage.application.port.MessageSignerPort
import com.daon.commerce.coupon.usage.application.port.UsageResultPublishPort
import com.daon.commerce.coupon.usage.domain.UsageCommandType
import com.daon.commerce.coupon.usage.presentation.consumer.dto.UsageCommandMessage
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.support.Acknowledgment
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import java.security.MessageDigest

@Component
@WorkerOnly
class UsageCommandListener(
    private val confirmUsageService: ConfirmUsageService,
    private val releaseUsageService: ReleaseUsageService,
    private val restoreUsageService: RestoreUsageService,
    private val usageResultPublishPort: UsageResultPublishPort,
    private val messageSignerPort: MessageSignerPort,
    private val objectMapper: ObjectMapper,
) {
    @KafkaListener(
        topics = [UsageKafkaConfig.USAGE_COMMANDS_TOPIC],
        groupId = "coupon-usage",
        concurrency = "3",
    )
    fun on(
        record: ConsumerRecord<String, String>,
        acknowledgment: Acknowledgment,
    ) {
        verifySignature(record)
        val message = objectMapper.readValue(record.value(), UsageCommandMessage::class.java)
        val result =
            when (message.type) {
                UsageCommandType.CONFIRM -> confirmUsageService(message.toConfirmCommand())
                UsageCommandType.RELEASE -> releaseUsageService(message.toReleaseCommand())
                UsageCommandType.RESTORE -> restoreUsageService(message.toRestoreCommand())
            }
        usageResultPublishPort.publish(message.toPublishResultCommand(result))
        acknowledgment.acknowledge()
    }

    private fun verifySignature(record: ConsumerRecord<String, String>) {
        val key = requireNotNull(record.key()) { "usage command has no key" }
        val body = requireNotNull(record.value()) { "usage command has no body" }
        val presented = record.headers().lastHeader(MessageSignerPort.SIGNATURE_HEADER)?.value()
        val expected = messageSignerPort.sign(topic = record.topic(), key = key, value = body)
        require(presented != null && MessageDigest.isEqual(expected.toByteArray(Charsets.UTF_8), presented)) {
            "usage command signature is missing or wrong"
        }
    }
}
