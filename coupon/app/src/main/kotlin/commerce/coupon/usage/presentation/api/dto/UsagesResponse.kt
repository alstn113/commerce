package commerce.coupon.usage.presentation.api.dto

import commerce.coupon.usage.application.dto.UsageHistoryView

data class UsagesResponse(val usages: List<UsageHistoryResponse>) {
    companion object {
        fun from(views: List<UsageHistoryView>) = UsagesResponse(views.map { UsageHistoryResponse.from(it) })
    }
}
