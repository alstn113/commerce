package com.daon.commerce.coupon.usage.presentation.api.dto

import com.daon.commerce.coupon.usage.application.dto.UsageSearchQuery

data class UsageSearchParams(
    val usageId: String?,
    val paymentAttemptId: String?,
) {
    fun toQuery(): UsageSearchQuery {
        return UsageSearchQuery(usageId = usageId, paymentAttemptId = paymentAttemptId)
    }
}
