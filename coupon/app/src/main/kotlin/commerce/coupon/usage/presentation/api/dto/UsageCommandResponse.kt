package commerce.coupon.usage.presentation.api.dto

import com.fasterxml.jackson.annotation.JsonInclude
import commerce.coupon.usage.application.dto.UsageCommandResult
import commerce.coupon.usage.application.dto.UsageOutcome

@JsonInclude(JsonInclude.Include.NON_NULL)
data class UsageCommandResponse(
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
    val replayed: Boolean? = null,
) {
    companion object {
        private val FINISH_OUTCOMES =
            setOf(UsageOutcome.RELEASED, UsageOutcome.RESTORED, UsageOutcome.NOT_RESTORED, UsageOutcome.COMPENSATED)

        fun from(result: UsageCommandResult): UsageCommandResponse {
            return UsageCommandResponse(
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
                replayed = result.replayed.takeIf { replayed -> replayed },
            )
        }
    }
}
