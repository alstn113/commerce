package commerce.coupon.usage.application

import commerce.coupon.common.application.port.UserCouponRepository
import commerce.coupon.common.domain.UserCouponStatus
import commerce.coupon.usage.application.dto.UsageCommandResult
import commerce.coupon.usage.application.dto.UsageOutcome
import commerce.coupon.usage.application.port.UsageRepository
import commerce.coupon.usage.domain.CouponUsage
import commerce.coupon.usage.domain.Seq
import commerce.coupon.usage.domain.UsageStatus
import org.springframework.stereotype.Component
import java.time.Clock

/** 해제는 release와 restore(확정 거절 건)가 함께 씁니다. */
@Component
class UsageReleaseHandler(private val usages: UsageRepository, private val coupons: UserCouponRepository, private val log: UsageCommandHandler, private val clock: Clock) {
    fun release(u: CouponUsage, hash: String, command: String): UsageCommandResult {
        check(coupons.move(u.userCouponId, u.attemptId, UserCouponStatus.RESERVED, UserCouponStatus.ISSUED))
        usages.setStatus(u.usageId, UsageStatus.RELEASED, clock.instant())
        return log.record(u.usageId, Seq.FINISH, command, hash, UsageCommandResult(UsageOutcome.RELEASED))
    }
}
