package com.commerce.coupon.usage.presentation.consumer

import com.commerce.coupon.usage.application.ConfirmUsageService
import com.commerce.coupon.usage.application.ReleaseUsageService
import com.commerce.coupon.usage.application.RestoreUsageService
import com.commerce.coupon.usage.application.UsageResultPublisher
import com.commerce.coupon.usage.domain.UsageCommandType
import com.commerce.coupon.usage.presentation.consumer.dto.UsageCommandMessage
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.support.Acknowledgment
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper

@Component
class UsageCommandListener(
    private val confirmUsageService: ConfirmUsageService,
    private val releaseUsageService: ReleaseUsageService,
    private val restoreUsageService: RestoreUsageService,
    private val usageResultPublisher: UsageResultPublisher,
    private val objectMapper: ObjectMapper,
) {
    @KafkaListener(
        topics = [USAGE_COMMANDS_TOPIC],
        groupId = USAGE_COMMANDS_GROUP,
        concurrency = "3",
    )
    fun on(record: ConsumerRecord<String, String>, acknowledgment: Acknowledgment) {
        val message = objectMapper.readValue(record.value(), UsageCommandMessage::class.java)
        val result =
            when (message.type) {
                UsageCommandType.CONFIRM -> confirmUsageService(message.toConfirmCommand())
                UsageCommandType.RELEASE -> releaseUsageService(message.toReleaseCommand())
                UsageCommandType.RESTORE -> restoreUsageService(message.toRestoreCommand())
            }
        usageResultPublisher.publish(message.toPublishResultCommand(result))
        acknowledgment.acknowledge()
    }

    companion object {
        const val USAGE_COMMANDS_TOPIC = "coupon-usage-commands"
        const val USAGE_COMMANDS_GROUP = "coupon-usage"
    }
}
