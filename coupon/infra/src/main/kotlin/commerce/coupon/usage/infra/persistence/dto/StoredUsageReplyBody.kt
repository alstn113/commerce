package commerce.coupon.usage.infra.persistence.dto

import com.fasterxml.jackson.annotation.JsonInclude
import commerce.coupon.usage.application.dto.UsageCommandResult
import commerce.coupon.usage.application.dto.UsageOutcome
import commerce.coupon.usage.domain.UsageStatus
import java.time.Instant

@JsonInclude(JsonInclude.Include.NON_NULL)
data class StoredUsageReplyBody(
    val code: String? = null,
    val usageId: String? = null,
    val discountAmount: Long? = null,
    val status: String? = null,
    val result: String? = null,
    val tombstone: Boolean? = null,
    val compensationCouponId: Long? = null,
    val expiresAt: String? = null,
    val reservedDiscount: Long? = null,
    val usageStatus: String? = null,
    val holderAttemptId: String? = null,
) {
    fun toResult(): UsageCommandResult {
        return UsageCommandResult(
            outcome = outcome(),
            usageId = usageId,
            discountAmount = discountAmount,
            reservedDiscount = reservedDiscount,
            usageStatus = usageStatus?.let { name -> UsageStatus.valueOf(name) },
            holderAttemptId = holderAttemptId,
            compensationCouponId = compensationCouponId,
            expiresAt = expiresAt?.let { text -> Instant.parse(text) },
            tombstone = tombstone == true,
        )
    }

    private fun outcome(): UsageOutcome {
        if (code != null) {
            return UsageOutcome.valueOf(code)
        }
        if (result != null) {
            return UsageOutcome.valueOf(result)
        }
        if (status == UsageOutcome.CONFIRMED.name) {
            return UsageOutcome.CONFIRMED
        }
        return UsageOutcome.RESERVED
    }

    companion object {
        private const val OK_STATUS = 200
        private const val UNPROCESSABLE_STATUS = 422

        private val FINISH_OUTCOMES =
            setOf(UsageOutcome.RELEASED, UsageOutcome.RESTORED, UsageOutcome.NOT_RESTORED, UsageOutcome.COMPENSATED)

        fun from(result: UsageCommandResult): StoredUsageReplyBody {
            return StoredUsageReplyBody(
                code = result.outcome.takeIf { outcome -> outcome.failure }?.name,
                usageId = result.usageId,
                discountAmount = result.discountAmount,
                status = result.outcome.takeIf { outcome -> outcome == UsageOutcome.CONFIRMED }?.name,
                result = result.outcome.takeIf { outcome -> outcome in FINISH_OUTCOMES }?.name,
                tombstone = result.tombstone.takeIf { tombstone -> tombstone },
                compensationCouponId = result.compensationCouponId,
                expiresAt = result.expiresAt?.toString(),
                reservedDiscount = result.reservedDiscount,
                usageStatus = result.usageStatus?.name,
                holderAttemptId = result.holderAttemptId,
            )
        }

        fun responseStatusOf(outcome: UsageOutcome): Int {
            return when (outcome) {
                UsageOutcome.RESERVED,
                UsageOutcome.CONFIRMED,
                UsageOutcome.RELEASED,
                UsageOutcome.RESTORED,
                UsageOutcome.NOT_RESTORED,
                UsageOutcome.COMPENSATED,
                -> OK_STATUS

                UsageOutcome.AMOUNT_MISMATCH -> UNPROCESSABLE_STATUS

                UsageOutcome.BAD_SEQ,
                UsageOutcome.BAD_REASON,
                UsageOutcome.BAD_FAULT,
                UsageOutcome.BAD_USAGE_ID,
                UsageOutcome.USAGE_NOT_FOUND,
                UsageOutcome.COUPON_NOT_FOUND,
                UsageOutcome.NO_RESERVATION,
                UsageOutcome.ALREADY_CONFIRMED,
                UsageOutcome.USAGE_CLOSED,
                UsageOutcome.COUPON_HELD,
                UsageOutcome.COUPON_EXPIRED,
                UsageOutcome.MIN_ORDER_AMOUNT_NOT_MET,
                UsageOutcome.IDEMPOTENCY_MISMATCH,
                UsageOutcome.CONFIRM_PENDING,
                -> throw IllegalArgumentException("$outcome is not recorded")
            }
        }
    }
}
