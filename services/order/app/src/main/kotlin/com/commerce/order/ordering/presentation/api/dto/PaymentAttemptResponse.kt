package com.commerce.order.ordering.presentation.api.dto

import com.commerce.order.ordering.application.dto.PaymentAttemptResult

data class PaymentAttemptResponse(
    val attemptId: String,
    val status: String,
    val usageId: String?,
    val amount: Long?,
) {
    companion object {
        fun from(result: PaymentAttemptResult): PaymentAttemptResponse {
            return PaymentAttemptResponse(
                attemptId = result.attemptId,
                status = result.status,
                usageId = result.usageId,
                amount = result.amount,
            )
        }
    }
}
