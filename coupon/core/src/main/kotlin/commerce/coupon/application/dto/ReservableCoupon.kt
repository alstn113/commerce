package commerce.coupon.application.dto

import commerce.coupon.domain.DiscountPolicy
import java.time.Instant

data class ReservableCoupon(val userId: Long, val expiresAt: Instant, val policy: DiscountPolicy)
