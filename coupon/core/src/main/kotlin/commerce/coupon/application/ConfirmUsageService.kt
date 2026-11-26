package commerce.coupon.application

import commerce.coupon.domain.Seq
import commerce.coupon.domain.UsageRules
import commerce.coupon.domain.UsageStatus
import commerce.coupon.domain.UserCouponStatus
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
    operator fun invoke(usageId: String, c: ConfirmCommand): Reply {
        if (c.seq != Seq.CONFIRM) return Reply.error(Reply.BAD_REQUEST, "BAD_SEQ")
        val hash = log.hash("confirm", usageId, c.discountAmount)
        val u = usages.lock(usageId) ?: return Reply.error(Reply.NOT_FOUND, "USAGE_NOT_FOUND")
        log.replay(usageId, Seq.CONFIRM, hash)?.let { return it }
        val now = clock.instant()
        return when (UsageRules.confirm(u, c.discountAmount)) {
            UsageRules.Confirm.NO_RESERVATION -> Reply.error(Reply.CONFLICT, "NO_RESERVATION", "usageStatus" to u.status.name)
            UsageRules.Confirm.REJECT_AMOUNT -> {
                // 완료 결과로 저장해 재전송에도 같은 422를 줍니다.
                usages.setStatus(usageId, UsageStatus.CONFIRM_REJECTED, now)
                log.record(usageId, Seq.CONFIRM, "confirm", hash, Reply.error(Reply.UNPROCESSABLE, "AMOUNT_MISMATCH", "reservedDiscount" to u.discount))
            }
            UsageRules.Confirm.CONFIRM -> {
                check(coupons.move(u.userCouponId, u.attemptId, UserCouponStatus.RESERVED, UserCouponStatus.USED))
                usages.setStatus(usageId, UsageStatus.CONFIRMED, now)
                log.record(usageId, Seq.CONFIRM, "confirm", hash, Reply.ok("status" to "CONFIRMED"))
            }
        }
    }
}
