package com.commerce.order.common.application

import java.time.Duration

data class PaymentPolicy(
    val payLimit: Duration,
    val reconcileAfter: Duration,
    val manualReviewAfter: Duration,
    val reservationLimit: Duration = Duration.ofMinutes(30),
) {
    init {
        require(!reservationLimit.isZero && !reservationLimit.isNegative)
    }
}
