package commerce.coupon.usage.application.dto

data class ReleaseUsageCommand(
    val usageId: String,
    val reason: String,
    val sequence: Int,
)
