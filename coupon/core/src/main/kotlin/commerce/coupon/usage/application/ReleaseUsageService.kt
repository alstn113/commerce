package commerce.coupon.usage.application

import commerce.coupon.usage.application.dto.ReleaseCommand
import commerce.coupon.usage.application.dto.UsageCommandResult
import commerce.coupon.usage.application.dto.UsageOutcome
import commerce.coupon.usage.application.port.UsageRepository
import commerce.coupon.usage.domain.RELEASE_REASONS
import commerce.coupon.usage.domain.Seq
import commerce.coupon.usage.domain.UsageRules
import commerce.coupon.usage.domain.UsageStatus
import commerce.coupon.usage.domain.parseUsageId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class ReleaseUsageService(
    private val usages: UsageRepository,
    private val releaser: UsageReleaseHandler,
    private val log: UsageCommandHandler,
    private val clock: Clock,
) {
    @Transactional
    operator fun invoke(usageId: String, c: ReleaseCommand): UsageCommandResult {
        if (c.seq != Seq.FINISH) return UsageCommandResult(UsageOutcome.BAD_SEQ)
        if (c.reason !in RELEASE_REASONS) return UsageCommandResult(UsageOutcome.BAD_REASON)
        val hash = log.hash("release", usageId, c.reason)
        val u = usages.lock(usageId) ?: return tombstone(usageId, hash)
        log.replay(usageId, Seq.FINISH, hash)?.let { return it }
        return when (UsageRules.release(u)) {
            UsageRules.Release.RELEASE -> releaser.release(u, hash, "release")
            UsageRules.Release.ALREADY_CONFIRMED -> UsageCommandResult(UsageOutcome.ALREADY_CONFIRMED)
            UsageRules.Release.CLOSED -> UsageCommandResult(UsageOutcome.USAGE_CLOSED, usageStatus = u.status)
        }
    }

    /**
     * 예약 없이 해제가 먼저 왔습니다(주문 서비스가 예약 응답을 못 받았거나, 예약 요청이 아직 길 위에 있음).
     * 종료된 사용 건을 남겨 두면, 늦게 도착한 같은 시도의 예약은 409로 막히고 쿠폰을 다시 잠그지 않습니다.
     */
    private fun tombstone(usageId: String, hash: String): UsageCommandResult {
        val (attemptId, couponId) = parseUsageId(usageId) ?: return UsageCommandResult(UsageOutcome.BAD_USAGE_ID)
        usages.insert(usageId, null, attemptId, couponId, UsageStatus.RELEASED, null, clock.instant())
        return log.record(usageId, Seq.FINISH, "release", hash, UsageCommandResult(UsageOutcome.RELEASED, tombstone = true))
    }
}
