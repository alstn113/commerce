package commerce.coupon.domain

import java.time.Instant

/** 사용 건 = 결제 시도 × 쿠폰. ID는 결정적이라 주문 서비스가 예약 응답 없이도 같은 ID로 해제할 수 있습니다. */
fun usageIdOf(paymentAttemptId: String, userCouponId: Long) = "${paymentAttemptId}_$userCouponId"

/** 규칙대로 쓴 ID만 받습니다. "a_01"을 받아 주면 늦은 reserve("a_1")가 그 묘비를 못 찾습니다. */
fun parseUsageId(usageId: String): Pair<String, Long>? {
    val attemptId = usageId.substringBeforeLast('_')
    val couponId = usageId.substringAfterLast('_').toLongOrNull() ?: return null
    return if (usageIdOf(attemptId, couponId) == usageId) attemptId to couponId else null
}

enum class UsageStatus {
    RESERVED, CONFIRMED, CONFIRM_REJECTED, RELEASED, RESTORED, NOT_RESTORED, COMPENSATED;

    /** 끝난 사용 건. 늦게 온 reserve는 저장된 응답보다 409가 우선입니다(51 §3-3). */
    val closed get() = this in setOf(RELEASED, RESTORED, NOT_RESTORED, COMPENSATED)
}

data class CouponUsage(val usageId: String, val attemptId: String, val userCouponId: Long, val status: UsageStatus, val discount: Long?)

/** 명령 순번(51 §3-4): reserve 1, confirm 2, release·restore 3. */
object Seq { const val RESERVE = 1; const val CONFIRM = 2; const val FINISH = 3 }

val RELEASE_REASONS = setOf("EXPIRED_UNPAID", "PAYMENT_FAILED", "APPROVAL_CANCELED")
val FAULTS = setOf("CUSTOMER", "SELLER")

/** 상태 전이 판단. DB를 모르는 순수 함수라 단위 테스트로 표를 그대로 확인할 수 있습니다. */
object UsageRules {
    enum class Confirm { CONFIRM, REJECT_AMOUNT, NO_RESERVATION }
    enum class Release { RELEASE, ALREADY_CONFIRMED, CLOSED }
    enum class Restore { TOO_EARLY, RELEASE, RESTORE, NOT_RESTORE, COMPENSATE, CLOSED }

    fun confirm(u: CouponUsage, requestedDiscount: Long): Confirm = when {
        u.status != UsageStatus.RESERVED -> Confirm.NO_RESERVATION
        requestedDiscount != u.discount -> Confirm.REJECT_AMOUNT // 주문 서비스 버그 신호
        else -> Confirm.CONFIRM
    }

    fun release(u: CouponUsage): Release = when (u.status) {
        UsageStatus.RESERVED, UsageStatus.CONFIRM_REJECTED -> Release.RELEASE
        UsageStatus.CONFIRMED -> Release.ALREADY_CONFIRMED // 확정 뒤는 해제가 아니라 복원
        else -> Release.CLOSED
    }

    /** @param couponExpiresAt 쿠폰 원래 만료일. 판정은 도착 시각이 아니라 취소 완료 시각 기준(51 §4-4). */
    fun restore(u: CouponUsage, couponExpiresAt: () -> Instant, cancelCompletedAt: Instant, fault: String): Restore = when (u.status) {
        UsageStatus.RESERVED -> Restore.TOO_EARLY // 확정 결과가 아직 없음: 저장하지 않고 나중에 다시
        UsageStatus.CONFIRM_REJECTED -> Restore.RELEASE // 확정이 영구 거절됐던 건은 해제로 끝
        UsageStatus.CONFIRMED -> when {
            couponExpiresAt().isAfter(cancelCompletedAt) -> Restore.RESTORE
            fault == "CUSTOMER" -> Restore.NOT_RESTORE
            else -> Restore.COMPENSATE
        }
        else -> Restore.CLOSED
    }
}
