package commerce.coupon.usage.presentation.api.dto

import commerce.coupon.usage.application.dto.UsageHistoryResult

data class UsagesResponse(val usages: List<UsageHistoryResponse>) {
    companion object {
        fun from(results: List<UsageHistoryResult>): UsagesResponse {
            return UsagesResponse(results.map { result -> UsageHistoryResponse.from(result) })
        }
    }
}
