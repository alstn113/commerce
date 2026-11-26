package commerce.coupon.application

import commerce.coupon.domain.COMPENSATION_VALIDITY
import commerce.coupon.domain.FAULTS
import commerce.coupon.domain.Seq
import commerce.coupon.domain.UsageRules
import commerce.coupon.domain.UsageStatus
import commerce.coupon.domain.UserCouponStatus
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
    operator fun invoke(usageId: String, c: RestoreCommand): Reply {
        if (c.seq != Seq.FINISH) return Reply.error(Reply.BAD_REQUEST, "BAD_SEQ")
        if (c.fault !in FAULTS) return Reply.error(Reply.BAD_REQUEST, "BAD_FAULT")
        val hash = log.hash("restore", usageId, c.cancelCompletedAt, c.fault)
        val u = usages.lock(usageId) ?: return Reply.error(Reply.NOT_FOUND, "USAGE_NOT_FOUND")
        log.replay(usageId, Seq.FINISH, hash)?.let { return it }
        val owner by lazy { coupons.lockOwner(u.userCouponId) }
        val now = clock.instant()
        return when (UsageRules.restore(u, { owner.expiresAt }, c.cancelCompletedAt, c.fault)) {
            UsageRules.Restore.TOO_EARLY -> Reply.error(Reply.TOO_EARLY, "CONFIRM_PENDING") // 저장 안 함, 순번도 안 씀
            UsageRules.Restore.RELEASE -> releaser.release(u, hash, "restore")
            UsageRules.Restore.RESTORE -> {
                check(coupons.move(u.userCouponId, u.attemptId, UserCouponStatus.USED, UserCouponStatus.ISSUED))
                usages.setStatus(usageId, UsageStatus.RESTORED, now)
                log.record(usageId, Seq.FINISH, "restore", hash, Reply.ok("result" to "RESTORED"))
            }
            UsageRules.Restore.NOT_RESTORE -> {
                usages.setStatus(usageId, UsageStatus.NOT_RESTORED, now)
                log.record(usageId, Seq.FINISH, "restore", hash, Reply.ok("result" to "NOT_RESTORED"))
            }
            UsageRules.Restore.COMPENSATE -> {
                // 원래 쿠폰을 되살리지 않고 보상 쿠폰 한 장. UNIQUE(source_usage_id)로 원 사용 건당 한 장.
                val expiresAt = now.plus(COMPENSATION_VALIDITY)
                val id = coupons.insert(owner.userId, owner.templateId, expiresAt, "COMPENSATION", null, usageId, now)
                usages.setStatus(usageId, UsageStatus.COMPENSATED, now)
                log.record(usageId, Seq.FINISH, "restore", hash,
                    Reply.ok("result" to "COMPENSATED", "compensationCouponId" to id, "expiresAt" to expiresAt.toString()))
            }
            UsageRules.Restore.CLOSED -> Reply.error(Reply.CONFLICT, "USAGE_CLOSED", "usageStatus" to u.status.name)
        }
    }
}
