package commerce.coupon.application

import commerce.coupon.domain.COMPENSATION_VALIDITY
import commerce.coupon.domain.CouponUsage
import commerce.coupon.domain.FAULTS
import commerce.coupon.domain.RELEASE_REASONS
import commerce.coupon.domain.Seq
import commerce.coupon.domain.UsageRules
import commerce.coupon.domain.UsageStatus
import commerce.coupon.domain.UserCouponStatus
import commerce.coupon.domain.parseUsageId
import commerce.coupon.domain.usageIdOf
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant

// 51 §3 처리 규칙. 모든 명령은 한 트랜잭션에서
// ① 사용 건 잠금 → ② 같은 순번 기록이 있으면 지문 비교(저장된 응답 / 422) → ③ 쿠폰 행 조건부 변경 + 사용 건 + 명령 기록 커밋.
// 잠금 순서는 어디서나 "사용 건 → 쿠폰"(반대로 잡는 곳이 있으면 데드락).

data class ReserveCommand(val orderId: Long, val paymentAttemptId: String, val userId: Long, val finalOrderAmount: Long)
data class ConfirmCommand(val discountAmount: Long, val seq: Int)
data class ReleaseCommand(val reason: String, val seq: Int)
data class RestoreCommand(val cancelCompletedAt: Instant, val fault: String, val seq: Int)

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

@Service
class FindUsagesService(private val usages: UsageRepository, private val log: CommandLogRepository) {
    operator fun invoke(usageId: String?, paymentAttemptId: String?): Reply {
        val rows = usages.findByUsageOrAttempt(usageId, paymentAttemptId)
        if (rows.isEmpty()) return Reply.error(Reply.NOT_FOUND, "USAGE_NOT_FOUND")
        return Reply.ok("usages" to rows.map { u ->
            mapOf("usageId" to u.usageId, "status" to u.status.name, "discountAmount" to u.discount,
                "commands" to log.list(u.usageId).map { mapOf("seq" to it.seq, "command" to it.command, "status" to it.code) })
        })
    }
}
