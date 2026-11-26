package commerce.coupon.application

import commerce.coupon.domain.CouponUsage
import commerce.coupon.domain.Seq
import commerce.coupon.domain.UsageStatus
import commerce.coupon.domain.UserCouponStatus
import commerce.coupon.domain.usageIdOf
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
    operator fun invoke(userCouponId: Long, c: ReserveCommand): Reply {
        val usageId = usageIdOf(c.paymentAttemptId, userCouponId)
        val hash = log.hash("reserve", userCouponId, c.orderId, c.paymentAttemptId, c.userId, c.finalOrderAmount)
        usages.lock(usageId)?.let { return replayReserve(it, hash) }

        val coupon = coupons.findReservable(userCouponId)
        if (coupon == null || coupon.userId != c.userId) return Reply.error(Reply.NOT_FOUND, "COUPON_NOT_FOUND")
        // 51 §4-1: 조건은 승인 전에 최종 금액으로 한 번에 검증하고, 할인액은 여기서 고정합니다.
        if (!coupon.policy.meetsMinimum(c.finalOrderAmount)) return Reply.error(Reply.UNPROCESSABLE, "MIN_ORDER_AMOUNT_NOT_MET")
        val discount = coupon.policy.discountFor(c.finalOrderAmount)
        val now = clock.instant()

        if (!coupons.tryReserve(userCouponId, c.userId, c.paymentAttemptId, now)) {
            // 진 쪽: 같은 예약이 동시에 들어와 먼저 커밋됐을 수 있으니 사용 건부터 다시 봅니다(잠금 순서 사용 건 → 쿠폰).
            usages.lock(usageId)?.let { return replayReserve(it, hash) }
            val (status, holder) = coupons.status(userCouponId) // 이유 판정은 잠금 없이
            return if (status == UserCouponStatus.ISSUED) Reply.error(Reply.UNPROCESSABLE, "COUPON_EXPIRED")
            else Reply.error(Reply.CONFLICT, "COUPON_HELD", "holderAttemptId" to holder)
        }
        usages.insert(usageId, c.orderId, c.paymentAttemptId, userCouponId, UsageStatus.RESERVED, discount, now)
        return log.record(usageId, Seq.RESERVE, "reserve", hash, Reply.ok("usageId" to usageId, "discountAmount" to discount))
    }

    private fun replayReserve(u: CouponUsage, hash: String): Reply {
        // 51 §3-3: 종료된 사용 건의 늦은 예약은 저장된 응답보다 409가 우선입니다.
        if (u.status.closed) return Reply.error(Reply.CONFLICT, "USAGE_CLOSED", "usageStatus" to u.status.name)
        return log.replay(u.usageId, Seq.RESERVE, hash) ?: Reply.error(Reply.CONFLICT, "USAGE_CLOSED", "usageStatus" to u.status.name)
    }
}
