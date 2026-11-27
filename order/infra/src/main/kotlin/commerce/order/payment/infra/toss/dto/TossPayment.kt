package commerce.order.payment.infra.toss.dto

data class TossPayment(
    val paymentKey: String,
    val orderId: String,
    val status: String,
    val totalAmount: Long,
    val balanceAmount: Long,
)
