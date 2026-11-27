package commerce.coupon.common.application.dto

import commerce.coupon.common.domain.UserCouponStatus
import java.time.Instant

data class UserCouponView(val id: Long, val templateId: Long, val status: UserCouponStatus, val holderAttemptId: String?, val expiresAt: Instant, val source: String)
