package commerce.coupon.usage.domain

import java.time.Duration
import java.time.Instant

val RELEASE_REASONS = setOf("EXPIRED_UNPAID", "PAYMENT_FAILED", "APPROVAL_CANCELED")
val FAULTS = setOf("CUSTOMER", "SELLER")

val COMPENSATION_VALIDITY: Duration = Duration.ofDays(7)

object UsageRules {
    enum class Confirm { CONFIRM, REJECT_AMOUNT, NO_RESERVATION }

    enum class Release { RELEASE, ALREADY_CONFIRMED, CLOSED }

    enum class Restore { TOO_EARLY, RELEASE, RESTORE, NOT_RESTORE, COMPENSATE, CLOSED }

    private const val CUSTOMER_FAULT = "CUSTOMER"

    fun confirm(
        usage: CouponUsage,
        requestedDiscount: Long,
    ): Confirm {
        if (usage.status != UsageStatus.RESERVED) {
            return Confirm.NO_RESERVATION
        }
        if (requestedDiscount != usage.discount) {
            return Confirm.REJECT_AMOUNT
        }
        return Confirm.CONFIRM
    }

    fun release(usage: CouponUsage): Release {
        return when (usage.status) {
            UsageStatus.RESERVED, UsageStatus.CONFIRM_REJECTED -> Release.RELEASE
            UsageStatus.CONFIRMED -> Release.ALREADY_CONFIRMED
            else -> Release.CLOSED
        }
    }

    fun restore(
        usage: CouponUsage,
        couponExpiresAt: () -> Instant,
        cancelCompletedAt: Instant,
        fault: String,
    ): Restore {
        return when (usage.status) {
            UsageStatus.RESERVED -> {
                Restore.TOO_EARLY
            }

            UsageStatus.CONFIRM_REJECTED -> {
                Restore.RELEASE
            }

            UsageStatus.CONFIRMED -> {
                restoreConfirmed(
                    couponExpiresAt = couponExpiresAt,
                    cancelCompletedAt = cancelCompletedAt,
                    fault = fault,
                )
            }

            else -> {
                Restore.CLOSED
            }
        }
    }

    private fun restoreConfirmed(
        couponExpiresAt: () -> Instant,
        cancelCompletedAt: Instant,
        fault: String,
    ): Restore {
        if (couponExpiresAt().isAfter(cancelCompletedAt)) {
            return Restore.RESTORE
        }
        if (fault == CUSTOMER_FAULT) {
            return Restore.NOT_RESTORE
        }
        return Restore.COMPENSATE
    }
}
