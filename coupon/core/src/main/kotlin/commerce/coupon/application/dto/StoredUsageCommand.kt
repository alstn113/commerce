package commerce.coupon.application.dto

data class StoredUsageCommand(val requestHash: String, val result: UsageCommandResult)
