package commerce.coupon.usage.application.dto

import commerce.coupon.usage.domain.UsageCommandType

data class PublishUsageResultCommand(
    val commandId: Long,
    val orderId: Long,
    val usageId: String,
    val type: UsageCommandType,
    val result: UsageCommandResult,
)
