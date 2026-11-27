package commerce.order.order.application.dto

data class PaymentAttemptView(val attemptId: String, val status: String, val usageId: String?, val amount: Long?)
