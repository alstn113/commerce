package commerce.order.payment.presentation.api.dto

import commerce.order.payment.application.dto.PayResult

data class PaymentResponse(val status: Int, val code: String, val attemptId: String?, val amount: Long?) {
    companion object {
        fun from(result: PayResult) = PaymentResponse(result.status, result.code, result.attemptId, result.amount)
    }
}
