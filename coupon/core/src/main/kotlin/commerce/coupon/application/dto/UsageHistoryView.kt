package commerce.coupon.application.dto

import commerce.coupon.domain.UsageStatus

data class UsageHistoryView(val usageId: String, val status: UsageStatus, val discountAmount: Long?, val commands: List<CommandRecord>)
