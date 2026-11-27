package commerce.order.outbox.domain

/** 쿠폰 서비스와 같은 규칙(결정적): 예약 응답 없이도 같은 ID로 해제할 수 있습니다. */
fun usageIdOf(paymentAttemptId: String, userCouponId: Long) = "${paymentAttemptId}_$userCouponId"
