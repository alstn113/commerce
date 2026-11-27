package commerce.coupon.common.application.dto

import commerce.coupon.common.domain.DiscountPolicy
import java.time.Instant

data class ReservableCoupon(
    val userId: Long,
    val expiresAt: Instant,
    val discountPolicy: DiscountPolicy,
)
