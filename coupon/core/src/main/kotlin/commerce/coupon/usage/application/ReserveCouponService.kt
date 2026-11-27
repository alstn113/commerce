package commerce.coupon.usage.application

import commerce.coupon.common.application.port.UserCouponRepository
import commerce.coupon.usage.application.dto.ReserveCommand
import commerce.coupon.usage.application.dto.UsageCommandResult
import commerce.coupon.usage.application.dto.UsageOutcome
import commerce.coupon.usage.application.port.UsageRepository
import commerce.coupon.usage.domain.CouponUsage
import commerce.coupon.usage.domain.Seq
import commerce.coupon.usage.domain.UsageStatus
import commerce.coupon.usage.domain.service.CouponReservationPolicy
import commerce.coupon.usage.domain.usageIdOf
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class ReserveCouponService(
    private val usages: UsageRepository,
    private val coupons: UserCouponRepository,
    private val log: UsageCommandHandler,
    private val clock: Clock,
) {
    @Transactional
    operator fun invoke(userCouponId: Long, c: ReserveCommand): UsageCommandResult {
        val usageId = usageIdOf(c.paymentAttemptId, userCouponId)
        val hash = log.hash("reserve", userCouponId, c.orderId, c.paymentAttemptId, c.userId, c.finalOrderAmount)
        usages.lock(usageId)?.let { return replayReserve(it, hash) }

        val coupon = coupons.findReservable(userCouponId)
        // 51 §4-1: 조건은 승인 전에 최종 금액으로 한 번에 검증하고, 할인액은 여기서 고정합니다.
        val discount = when (val decision = CouponReservationPolicy.decide(coupon?.userId, c.userId, coupon?.policy, c.finalOrderAmount)) {
            CouponReservationPolicy.Decision.CouponNotFound -> return UsageCommandResult(UsageOutcome.COUPON_NOT_FOUND)
            CouponReservationPolicy.Decision.MinimumNotMet -> return UsageCommandResult(UsageOutcome.MIN_ORDER_AMOUNT_NOT_MET)
            is CouponReservationPolicy.Decision.Reserve -> decision.discount
        }
        val now = clock.instant()

        if (!coupons.tryReserve(userCouponId, c.userId, c.paymentAttemptId, now)) {
            // 진 쪽: 같은 예약이 동시에 들어와 먼저 커밋됐을 수 있으니 사용 건부터 다시 봅니다(잠금 순서 사용 건 → 쿠폰).
            usages.lock(usageId)?.let { return replayReserve(it, hash) }
            val (status, holder) = coupons.status(userCouponId) // 이유 판정은 잠금 없이
            return when (CouponReservationPolicy.lossReason(status)) {
                CouponReservationPolicy.Loss.EXPIRED -> UsageCommandResult(UsageOutcome.COUPON_EXPIRED)
                CouponReservationPolicy.Loss.HELD -> UsageCommandResult(UsageOutcome.COUPON_HELD, holderAttemptId = holder)
            }
        }
        usages.insert(usageId, c.orderId, c.paymentAttemptId, userCouponId, UsageStatus.RESERVED, discount, now)
        return log.record(usageId, Seq.RESERVE, "reserve", hash, UsageCommandResult(UsageOutcome.RESERVED, usageId = usageId, discountAmount = discount))
    }

    private fun replayReserve(u: CouponUsage, hash: String): UsageCommandResult {
        // 51 §3-3: 종료된 사용 건의 늦은 예약은 저장된 응답보다 409가 우선입니다.
        if (u.status.closed) return UsageCommandResult(UsageOutcome.USAGE_CLOSED, usageStatus = u.status)
        return log.replay(u.usageId, Seq.RESERVE, hash) ?: UsageCommandResult(UsageOutcome.USAGE_CLOSED, usageStatus = u.status)
    }
}
