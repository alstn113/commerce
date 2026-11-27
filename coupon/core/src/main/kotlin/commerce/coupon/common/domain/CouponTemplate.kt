package commerce.coupon.common.domain

import java.time.Duration
import java.time.Instant

/** @param firstCome 선착순 이벤트 쿠폰: 동기 발급 대신 응모(Redis 판정) → 큐 → 발급 */
data class CouponTemplate(val id: Long, val policy: DiscountPolicy, val maxIssueCount: Int, val validDays: Int, val firstCome: Boolean = false) {
    fun expiresAt(issuedAt: Instant): Instant = issuedAt.plus(Duration.ofDays(validDays.toLong()))
}
