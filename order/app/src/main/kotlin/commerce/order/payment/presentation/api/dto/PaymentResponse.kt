package commerce.order.payment.presentation.api.dto

import commerce.order.payment.application.dto.PayOutcome
import commerce.order.payment.application.dto.PayResult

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
            return when (result.outcome) {
                PayOutcome.READY, PayOutcome.PAID -> 200
                PayOutcome.PAYMENT_UNKNOWN -> 202
                PayOutcome.AMOUNT_TAMPERED -> 400
                PayOutcome.CARD_DECLINED -> 402
                PayOutcome.ATTEMPT_NOT_READY, PayOutcome.ORDER_EXPIRED -> 409
                PayOutcome.AMOUNT_TOO_SMALL -> 422
                PayOutcome.COUPON_UNAVAILABLE, PayOutcome.PG_UNAVAILABLE -> 503
                PayOutcome.COUPON_REFUSED -> checkNotNull(result.couponRefusal).status
            }
        }
    }
}
