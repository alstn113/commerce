package commerce.order.payment.application.dto

data class PayResult(val status: Int, val code: String, val attemptId: String?, val amount: Long? = null)
