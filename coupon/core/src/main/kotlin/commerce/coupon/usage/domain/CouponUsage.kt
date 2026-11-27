package commerce.coupon.usage.domain

data class CouponUsage(val usageId: String, val attemptId: String, val userCouponId: Long, val status: UsageStatus, val discount: Long?)

/** 사용 건 = 결제 시도 × 쿠폰. ID는 결정적이라 주문 서비스가 예약 응답 없이도 같은 ID로 해제할 수 있습니다. */
fun usageIdOf(paymentAttemptId: String, userCouponId: Long) = "${paymentAttemptId}_$userCouponId"

/** 규칙대로 쓴 ID만 받습니다. "a_01"을 받아 주면 늦은 reserve("a_1")가 그 묘비를 못 찾습니다. */
fun parseUsageId(usageId: String): Pair<String, Long>? {
    val attemptId = usageId.substringBeforeLast('_')
    val couponId = usageId.substringAfterLast('_').toLongOrNull() ?: return null
    return if (usageIdOf(attemptId, couponId) == usageId) attemptId to couponId else null
}
