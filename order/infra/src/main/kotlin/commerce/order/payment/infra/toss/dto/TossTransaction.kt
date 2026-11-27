package commerce.order.payment.infra.toss.dto

import java.time.Instant

data class TossTransaction(
    val transactionKey: String,
    val paymentKey: String,
    val orderId: String,
    val status: String,
    val amount: Long,
    val transactionAt: Instant,
)
