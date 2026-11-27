package commerce.order.order.presentation.api.dto

import commerce.order.order.application.dto.PaymentAttemptView

data class PaymentAttemptResponse(val attemptId: String, val status: String, val usageId: String?, val amount: Long?) {
    companion object {
        fun from(view: PaymentAttemptView) = PaymentAttemptResponse(view.attemptId, view.status, view.usageId, view.amount)
    }
}
