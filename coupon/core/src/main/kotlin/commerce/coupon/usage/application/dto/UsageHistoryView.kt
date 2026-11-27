package commerce.coupon.usage.application.dto

import commerce.coupon.usage.domain.UsageStatus

data class UsageHistoryView(val usageId: String, val status: UsageStatus, val discountAmount: Long?, val commands: List<CommandRecord>)
