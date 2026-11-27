package commerce.coupon.presentation.api.dto

import commerce.coupon.application.dto.UsageHistoryView

data class UsagesResponse(val usages: List<UsageHistoryResponse>) {
    companion object {
        fun from(views: List<UsageHistoryView>) = UsagesResponse(views.map { UsageHistoryResponse.from(it) })
    }
}
