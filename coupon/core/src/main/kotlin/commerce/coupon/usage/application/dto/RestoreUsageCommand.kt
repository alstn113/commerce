package commerce.coupon.usage.application.dto

import java.time.Instant

data class RestoreUsageCommand(
    val usageId: String,
    val cancelCompletedAt: Instant,
    val fault: String,
    val sequence: Int,
)
