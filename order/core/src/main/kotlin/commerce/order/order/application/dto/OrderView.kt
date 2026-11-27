package commerce.order.order.application.dto

data class OrderView(
    val orderId: Long,
    val userId: Long,
    val status: String,
    val totalAmount: Long,
    val discountAmount: Long,
    val paidAmount: Long,
    val activeAttemptId: String?,
    val couponResult: String?,
    val units: List<OrderUnitView>,
    val attempts: List<PaymentAttemptView>,
)
