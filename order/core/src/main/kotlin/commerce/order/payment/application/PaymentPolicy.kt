package commerce.order.payment.application

import java.time.Duration

data class PaymentPolicy(
    val payLimit: Duration,
    val reconcileAfter: Duration,
    val manualReviewAfter: Duration,
)
