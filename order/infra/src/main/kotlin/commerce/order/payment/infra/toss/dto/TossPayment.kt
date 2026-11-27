package commerce.order.payment.infra.toss.dto

/** Payment 객체 중 쓰는 필드. status: READY, IN_PROGRESS, DONE, CANCELED, PARTIAL_CANCELED, ABORTED, EXPIRED */
data class TossPayment(val paymentKey: String, val orderId: String, val status: String, val totalAmount: Long, val balanceAmount: Long)
