package commerce.order.order.application.dto

data class HeldOrder(
    val attemptId: String,
    val paymentKey: String,
    val usageId: String?,
    val remainingPaid: Long,
)
