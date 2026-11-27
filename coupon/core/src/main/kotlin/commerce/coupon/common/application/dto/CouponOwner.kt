package commerce.coupon.common.application.dto

import java.time.Instant

data class CouponOwner(
    val userId: Long,
    val templateId: Long,
    val expiresAt: Instant,
)
