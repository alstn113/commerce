package com.commerce.order.common.application

import java.time.Duration

data class PaymentPolicy(
    val payLimit: Duration,
    val payingReconcileAfter: Duration,
    val unknownReconcileAfter: Duration,
    val manualReviewAfter: Duration,
    val reservationLimit: Duration = Duration.ofMinutes(30),
) {
    init {
        require(payingReconcileAfter > Duration.ZERO && unknownReconcileAfter > Duration.ZERO)
        require(!reservationLimit.isZero && !reservationLimit.isNegative)
    }
}
