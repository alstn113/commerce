package com.daon.commerce.order.payment.presentation.api.dto

import com.daon.commerce.order.payment.application.dto.PayOutcome
import com.daon.commerce.order.payment.application.dto.PayResult
import org.springframework.http.HttpStatus

data class PaymentResponse(
    val status: Int,
    val code: String,
    val attemptId: String?,
    val amount: Long?,
) {
    companion object {
        fun from(result: PayResult): PaymentResponse {
            return PaymentResponse(
                status = statusOf(result),
                code = result.code,
                attemptId = result.attemptId,
                amount = result.amount,
            )
        }

        private fun statusOf(result: PayResult): Int {
            val status = when (result.outcome) {
                PayOutcome.READY, PayOutcome.PAID -> HttpStatus.OK
                PayOutcome.PAYMENT_UNKNOWN -> HttpStatus.ACCEPTED
                PayOutcome.AMOUNT_TAMPERED -> HttpStatus.BAD_REQUEST
                PayOutcome.CARD_DECLINED -> HttpStatus.PAYMENT_REQUIRED
                PayOutcome.ATTEMPT_NOT_READY, PayOutcome.ORDER_EXPIRED -> HttpStatus.CONFLICT
                PayOutcome.AMOUNT_TOO_SMALL -> HttpStatus.UNPROCESSABLE_CONTENT
                PayOutcome.COUPON_UNAVAILABLE, PayOutcome.PG_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE
                PayOutcome.COUPON_REFUSED -> return checkNotNull(result.couponRefusal).status
            }
            return status.value()
        }
    }
}
