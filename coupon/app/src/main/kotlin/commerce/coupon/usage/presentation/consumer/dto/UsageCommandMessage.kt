package commerce.coupon.usage.presentation.consumer.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import commerce.coupon.usage.application.dto.ConfirmUsageCommand
import commerce.coupon.usage.application.dto.PublishUsageResultCommand
import commerce.coupon.usage.application.dto.ReleaseUsageCommand
import commerce.coupon.usage.application.dto.RestoreUsageCommand
import commerce.coupon.usage.application.dto.UsageCommandResult
import commerce.coupon.usage.domain.CancelFault
import commerce.coupon.usage.domain.CommandSequence
import commerce.coupon.usage.domain.ReleaseReason
import commerce.coupon.usage.domain.UsageCommandType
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
