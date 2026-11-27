package com.daon.commerce.coupon.usage.presentation.consumer.dto

import com.daon.commerce.coupon.usage.application.dto.ConfirmUsageCommand
import com.daon.commerce.coupon.usage.application.dto.PublishUsageResultCommand
import com.daon.commerce.coupon.usage.application.dto.ReleaseUsageCommand
import com.daon.commerce.coupon.usage.application.dto.RestoreUsageCommand
import com.daon.commerce.coupon.usage.application.dto.UsageCommandResult
import com.daon.commerce.coupon.usage.domain.CancelFault
import com.daon.commerce.coupon.usage.domain.CommandSequence
import com.daon.commerce.coupon.usage.domain.ReleaseReason
import com.daon.commerce.coupon.usage.domain.UsageCommandType
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import java.time.Instant

@JsonIgnoreProperties(ignoreUnknown = true)
data class UsageCommandMessage(
    val commandId: Long,
    val type: UsageCommandType,
    val orderId: Long,
    val usageId: String,
    val data: Data,
) {
    fun toConfirmCommand(): ConfirmUsageCommand {
        return ConfirmUsageCommand(
            usageId = usageId,
            discountAmount = requireNotNull(data.discountAmount) { "CONFIRM command $commandId has no discountAmount" },
            sequence = CommandSequence.CONFIRM,
        )
    }

    fun toReleaseCommand(): ReleaseUsageCommand {
        return ReleaseUsageCommand(
            usageId = usageId,
            reason = requireNotNull(data.reason) { "RELEASE command $commandId has no reason" },
            sequence = CommandSequence.FINISH,
        )
    }

    fun toRestoreCommand(): RestoreUsageCommand {
        return RestoreUsageCommand(
            usageId = usageId,
            cancelCompletedAt = requireNotNull(data.cancelCompletedAt) {
                "RESTORE command $commandId has no cancelCompletedAt"
            },
            fault = requireNotNull(data.fault) { "RESTORE command $commandId has no fault" },
            sequence = CommandSequence.FINISH,
        )
    }

    fun toPublishResultCommand(result: UsageCommandResult): PublishUsageResultCommand {
        return PublishUsageResultCommand(
            commandId = commandId,
            orderId = orderId,
            usageId = usageId,
            type = type,
            result = result,
        )
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Data(
        val discountAmount: Long? = null,
        val reason: ReleaseReason? = null,
        val cancelCompletedAt: Instant? = null,
        val fault: CancelFault? = null,
    )
}
