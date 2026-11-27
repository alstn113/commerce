package com.daon.commerce.order.outbox.domain

fun usageIdOf(
    paymentAttemptId: String,
    userCouponId: Long,
): String {
    return "${paymentAttemptId}_$userCouponId"
}
