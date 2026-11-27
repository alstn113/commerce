package commerce.coupon.usage.infra.kafka.dto

import com.fasterxml.jackson.annotation.JsonInclude
import commerce.coupon.usage.application.dto.PublishUsageResultCommand
import commerce.coupon.usage.application.dto.UsageOutcome
import commerce.coupon.usage.domain.UsageCommandType

@JsonInclude(JsonInclude.Include.NON_NULL)
data class UsageResultMessage(
    val commandId: Long,
    val orderId: Long,
    val usageId: String,
    val type: UsageCommandType,
    val kind: UsageResultKind,
    val outcome: UsageOutcome,
    val compensationCouponId: Long?,
    val expiresAt: String?,
) {
    companion object {
        fun from(command: PublishUsageResultCommand): UsageResultMessage {
            val result = command.result
            return UsageResultMessage(
                commandId = command.commandId,
                orderId = command.orderId,
                usageId = command.usageId,
                type = command.type,
                kind = UsageResultKind.of(result.outcome),
                outcome = result.outcome,
                compensationCouponId = result.compensationCouponId,
                expiresAt = result.expiresAt?.toString(),
            )
        }
    }
}
