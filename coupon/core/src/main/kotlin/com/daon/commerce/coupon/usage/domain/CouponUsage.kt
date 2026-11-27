package com.daon.commerce.coupon.usage.domain

data class CouponUsage(
    val usageId: String,
    val attemptId: String,
    val userCouponId: Long,
    val status: UsageStatus,
    val discount: Long?,
)

fun usageIdOf(
    paymentAttemptId: String,
    userCouponId: Long,
): String {
    return "${paymentAttemptId}_$userCouponId"
}

fun parseUsageId(usageId: String): Pair<String, Long>? {
    val attemptId = usageId.substringBeforeLast('_')
    val couponId = usageId.substringAfterLast('_').toLongOrNull() ?: return null
    if (usageIdOf(paymentAttemptId = attemptId, userCouponId = couponId) != usageId) {
        return null
    }
    return attemptId to couponId
}
