package commerce.coupon.issue.application

import commerce.coupon.common.application.port.UserCouponRepository
import commerce.coupon.common.domain.displayStatus
import commerce.coupon.issue.application.dto.UserCouponResult
import org.springframework.stereotype.Service
import java.time.Clock

@Service
class GetUserCouponsService(private val coupons: UserCouponRepository, private val clock: Clock) {
    operator fun invoke(userId: Long): List<UserCouponResult> {
        val now = clock.instant()
        return coupons.listByUser(userId).map {
            UserCouponResult(
                userCouponId = it.id,
                templateId = it.templateId,
                status = displayStatus(it.status, it.expiresAt, now),
                holderAttemptId = it.holderAttemptId,
                expiresAt = it.expiresAt,
                source = it.source,
            )
        }
    }
}
