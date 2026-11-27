package com.daon.commerce.order.order.presentation.api.dto

import com.daon.commerce.order.order.application.dto.PaymentAttemptResult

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
