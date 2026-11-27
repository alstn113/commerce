package commerce.order.reconciliation.domain

import commerce.order.payment.domain.AttemptStatus
import java.time.Instant

data class OurPayment(
    val attemptId: String,
    val status: AttemptStatus,
    val approvedAt: Instant?,
    val amount: Long?,
    val canceledAmount: Long,
)
