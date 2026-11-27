package commerce.coupon.usage.domain

import java.time.Duration
import java.time.Instant

val RELEASE_REASONS = setOf("EXPIRED_UNPAID", "PAYMENT_FAILED", "APPROVAL_CANCELED")
val FAULTS = setOf("CUSTOMER", "SELLER")

/** 보상 쿠폰 만료: 보상일 + 7일(51 §2). */
val COMPENSATION_VALIDITY: Duration = Duration.ofDays(7)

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
