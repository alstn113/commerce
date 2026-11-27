package commerce.coupon.common.application.dto

import commerce.coupon.common.domain.UserCouponStatus
import java.time.Instant

data class StoredUserCouponResult(
    val id: Long,
    val templateId: Long,
    val status: UserCouponStatus,
    val holderAttemptId: String?,
    val expiresAt: Instant,
    val source: String,
)
