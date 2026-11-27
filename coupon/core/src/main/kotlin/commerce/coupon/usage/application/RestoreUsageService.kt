package commerce.coupon.usage.application

import commerce.coupon.common.application.port.UserCouponRepository
import commerce.coupon.common.domain.UserCouponStatus
import commerce.coupon.usage.application.dto.RestoreCommand
import commerce.coupon.usage.application.dto.UsageCommandResult
import commerce.coupon.usage.application.dto.UsageOutcome
import commerce.coupon.usage.application.port.UsageRepository
import commerce.coupon.usage.domain.COMPENSATION_VALIDITY
import commerce.coupon.usage.domain.FAULTS
import commerce.coupon.usage.domain.Seq
import commerce.coupon.usage.domain.UsageRules
import commerce.coupon.usage.domain.UsageStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class RestoreUsageService(
    private val usages: UsageRepository,
    private val coupons: UserCouponRepository,
    private val releaser: UsageReleaseHandler,
    private val log: UsageCommandHandler,
    private val clock: Clock,
) {
    @Transactional
    operator fun invoke(usageId: String, c: RestoreCommand): UsageCommandResult {
        if (c.seq != Seq.FINISH) return UsageCommandResult(UsageOutcome.BAD_SEQ)
        if (c.fault !in FAULTS) return UsageCommandResult(UsageOutcome.BAD_FAULT)
        val hash = log.hash("restore", usageId, c.cancelCompletedAt, c.fault)
        val u = usages.lock(usageId) ?: return UsageCommandResult(UsageOutcome.USAGE_NOT_FOUND)
        log.replay(usageId, Seq.FINISH, hash)?.let { return it }
        val owner by lazy { coupons.lockOwner(u.userCouponId) }
        val now = clock.instant()
        return when (UsageRules.restore(u, { owner.expiresAt }, c.cancelCompletedAt, c.fault)) {
            UsageRules.Restore.TOO_EARLY -> UsageCommandResult(UsageOutcome.CONFIRM_PENDING) // 저장 안 함, 순번도 안 씀
            UsageRules.Restore.RELEASE -> releaser.release(u, hash, "restore")
            UsageRules.Restore.RESTORE -> {
                check(coupons.move(u.userCouponId, u.attemptId, UserCouponStatus.USED, UserCouponStatus.ISSUED))
                usages.setStatus(usageId, UsageStatus.RESTORED, now)
                log.record(usageId, Seq.FINISH, "restore", hash, UsageCommandResult(UsageOutcome.RESTORED))
            }
            UsageRules.Restore.NOT_RESTORE -> {
                usages.setStatus(usageId, UsageStatus.NOT_RESTORED, now)
                log.record(usageId, Seq.FINISH, "restore", hash, UsageCommandResult(UsageOutcome.NOT_RESTORED))
            }
            UsageRules.Restore.COMPENSATE -> {
                // 원래 쿠폰을 되살리지 않고 보상 쿠폰 한 장. UNIQUE(source_usage_id)로 원 사용 건당 한 장.
                val expiresAt = now.plus(COMPENSATION_VALIDITY)
                val id = coupons.insert(owner.userId, owner.templateId, expiresAt, "COMPENSATION", null, usageId, now)
                usages.setStatus(usageId, UsageStatus.COMPENSATED, now)
                log.record(usageId, Seq.FINISH, "restore", hash,
                    UsageCommandResult(UsageOutcome.COMPENSATED, compensationCouponId = id, expiresAt = expiresAt))
            }
            UsageRules.Restore.CLOSED -> UsageCommandResult(UsageOutcome.USAGE_CLOSED, usageStatus = u.status)
        }
    }
}
