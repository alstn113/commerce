package commerce.coupon.usage.application

import commerce.coupon.common.application.port.UserCouponRepository
import commerce.coupon.common.domain.UserCouponStatus
import commerce.coupon.usage.application.dto.ConfirmCommand
import commerce.coupon.usage.application.dto.UsageCommandResult
import commerce.coupon.usage.application.dto.UsageOutcome
import commerce.coupon.usage.application.port.UsageRepository
import commerce.coupon.usage.domain.Seq
import commerce.coupon.usage.domain.UsageRules
import commerce.coupon.usage.domain.UsageStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class ConfirmUsageService(
    private val usages: UsageRepository,
    private val coupons: UserCouponRepository,
    private val log: UsageCommandHandler,
    private val clock: Clock,
) {
    @Transactional
    operator fun invoke(usageId: String, c: ConfirmCommand): UsageCommandResult {
        if (c.seq != Seq.CONFIRM) return UsageCommandResult(UsageOutcome.BAD_SEQ)
        val hash = log.hash("confirm", usageId, c.discountAmount)
        val u = usages.lock(usageId) ?: return UsageCommandResult(UsageOutcome.USAGE_NOT_FOUND)
        log.replay(usageId, Seq.CONFIRM, hash)?.let { return it }
        val now = clock.instant()
        return when (UsageRules.confirm(u, c.discountAmount)) {
            UsageRules.Confirm.NO_RESERVATION -> UsageCommandResult(UsageOutcome.NO_RESERVATION, usageStatus = u.status)
            UsageRules.Confirm.REJECT_AMOUNT -> {
                // 완료 결과로 저장해 재전송에도 같은 422를 줍니다.
                usages.setStatus(usageId, UsageStatus.CONFIRM_REJECTED, now)
                log.record(usageId, Seq.CONFIRM, "confirm", hash, UsageCommandResult(UsageOutcome.AMOUNT_MISMATCH, reservedDiscount = u.discount))
            }
            UsageRules.Confirm.CONFIRM -> {
                check(coupons.move(u.userCouponId, u.attemptId, UserCouponStatus.RESERVED, UserCouponStatus.USED))
                usages.setStatus(usageId, UsageStatus.CONFIRMED, now)
                log.record(usageId, Seq.CONFIRM, "confirm", hash, UsageCommandResult(UsageOutcome.CONFIRMED))
            }
        }
    }
}
