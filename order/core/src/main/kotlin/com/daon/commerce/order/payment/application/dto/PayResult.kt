package com.daon.commerce.order.payment.application.dto

import com.daon.commerce.order.outbox.domain.ReserveResult

data class PayResult(
    val outcome: PayOutcome,
    val attemptId: String?,
    val amount: Long? = null,
    val couponRefusal: ReserveResult.Refused? = null,
) {
    val code: String
        get() {
            return couponRefusal?.reason ?: outcome.name
        }
}
