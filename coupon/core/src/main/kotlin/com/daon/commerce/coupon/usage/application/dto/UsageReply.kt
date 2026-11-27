package com.daon.commerce.coupon.usage.application.dto

import com.daon.commerce.coupon.usage.domain.UsageStatus
import java.time.Instant

data class UsageReply(
    val code: UsageOutcome? = null,
    val usageId: String? = null,
    val discountAmount: Long? = null,
    val status: UsageOutcome? = null,
    val result: UsageOutcome? = null,
    val tombstone: Boolean? = null,
    val compensationCouponId: Long? = null,
    val expiresAt: String? = null,
    val reservedDiscount: Long? = null,
    val usageStatus: UsageStatus? = null,
    val holderAttemptId: String? = null,
    val replayed: Boolean? = null,
) {
    fun toResult(): UsageCommandResult {
        return UsageCommandResult(
            outcome = code ?: result ?: status ?: UsageOutcome.RESERVED,
            usageId = usageId,
            discountAmount = discountAmount,
            reservedDiscount = reservedDiscount,
            usageStatus = usageStatus,
            holderAttemptId = holderAttemptId,
            compensationCouponId = compensationCouponId,
            expiresAt = expiresAt?.let { text -> Instant.parse(text) },
            tombstone = tombstone == true,
        )
    }

    companion object {
        private val FINISH_OUTCOMES =
            setOf(UsageOutcome.RELEASED, UsageOutcome.RESTORED, UsageOutcome.NOT_RESTORED, UsageOutcome.COMPENSATED)

        fun from(result: UsageCommandResult): UsageReply {
            val outcome = result.outcome
            return UsageReply(
                code = if (outcome.failure) outcome else null,
                usageId = result.usageId,
                discountAmount = result.discountAmount,
                status = if (outcome == UsageOutcome.CONFIRMED) outcome else null,
                result = if (outcome in FINISH_OUTCOMES) outcome else null,
                tombstone = if (result.tombstone) true else null,
                compensationCouponId = result.compensationCouponId,
                expiresAt = result.expiresAt?.toString(),
                reservedDiscount = result.reservedDiscount,
                usageStatus = result.usageStatus,
                holderAttemptId = result.holderAttemptId,
                replayed = if (result.replayed) true else null,
            )
        }
    }
}
