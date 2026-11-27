package commerce.order.application.dto

data class PayResult(val status: Int, val code: String, val attemptId: String?, val amount: Long? = null)
