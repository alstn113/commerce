package commerce.coupon.application

import commerce.coupon.application.dto.UserCouponResult
import commerce.coupon.application.port.UserCouponRepository
import commerce.coupon.domain.displayStatus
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
