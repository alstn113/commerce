package commerce.coupon.application

import commerce.coupon.domain.CouponUsage
import commerce.coupon.domain.RELEASE_REASONS
import commerce.coupon.domain.Seq
import commerce.coupon.domain.UsageRules
import commerce.coupon.domain.UsageStatus
import commerce.coupon.domain.UserCouponStatus
import commerce.coupon.domain.parseUsageId
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/** 해제는 release와 restore(확정 거절 건)가 함께 씁니다. */
@Component
class UsageReleaseHandler(private val usages: UsageRepository, private val coupons: UserCouponRepository, private val log: UsageCommandHandler, private val clock: Clock) {
    fun release(u: CouponUsage, hash: String, command: String): Reply {
        check(coupons.move(u.userCouponId, u.attemptId, UserCouponStatus.RESERVED, UserCouponStatus.ISSUED))
        usages.setStatus(u.usageId, UsageStatus.RELEASED, clock.instant())
        return log.record(u.usageId, Seq.FINISH, command, hash, Reply.ok("result" to "RELEASED"))
    }
}

@Service
class ReleaseUsageService(
    private val usages: UsageRepository,
    private val releaser: UsageReleaseHandler,
    private val log: UsageCommandHandler,
    private val clock: Clock,
) {
    @Transactional
    operator fun invoke(usageId: String, c: ReleaseCommand): Reply {
        if (c.seq != Seq.FINISH) return Reply.error(Reply.BAD_REQUEST, "BAD_SEQ")
        if (c.reason !in RELEASE_REASONS) return Reply.error(Reply.BAD_REQUEST, "BAD_REASON")
        val hash = log.hash("release", usageId, c.reason)
        val u = usages.lock(usageId) ?: return tombstone(usageId, hash)
        log.replay(usageId, Seq.FINISH, hash)?.let { return it }
        return when (UsageRules.release(u)) {
            UsageRules.Release.RELEASE -> releaser.release(u, hash, "release")
            UsageRules.Release.ALREADY_CONFIRMED -> Reply.error(Reply.CONFLICT, "ALREADY_CONFIRMED")
            UsageRules.Release.CLOSED -> Reply.error(Reply.CONFLICT, "USAGE_CLOSED", "usageStatus" to u.status.name)
        }
    }

    /**
     * 예약 없이 해제가 먼저 왔습니다(주문 서비스가 예약 응답을 못 받았거나, 예약 요청이 아직 길 위에 있음).
     * 종료된 사용 건을 남겨 두면, 늦게 도착한 같은 시도의 예약은 409로 막히고 쿠폰을 다시 잠그지 않습니다.
     */
    private fun tombstone(usageId: String, hash: String): Reply {
        val (attemptId, couponId) = parseUsageId(usageId) ?: return Reply.error(Reply.BAD_REQUEST, "BAD_USAGE_ID")
        usages.insert(usageId, null, attemptId, couponId, UsageStatus.RELEASED, null, clock.instant())
        return log.record(usageId, Seq.FINISH, "release", hash, Reply.ok("result" to "RELEASED", "tombstone" to true))
    }
}
