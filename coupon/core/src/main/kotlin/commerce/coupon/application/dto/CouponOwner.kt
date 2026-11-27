package commerce.coupon.application.dto

import java.time.Instant

data class CouponOwner(val userId: Long, val templateId: Long, val expiresAt: Instant)
