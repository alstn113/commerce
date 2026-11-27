package commerce.order.reconciliation.application.dto

import java.time.Instant

data class StuckAttempt(
    val id: String,
    val paymentKey: String,
    val amount: Long,
    val createdAt: Instant,
)
