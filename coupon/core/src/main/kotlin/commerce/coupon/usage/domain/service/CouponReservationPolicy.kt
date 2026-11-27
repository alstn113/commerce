package commerce.coupon.usage.domain.service

import commerce.coupon.common.domain.DiscountPolicy
import commerce.coupon.common.domain.UserCouponStatus

object CouponReservationPolicy {
    sealed interface Decision {
        data class Reserve(val discount: Long) : Decision

        data object CouponNotFound : Decision

        data object MinimumNotMet : Decision
    }

    enum class Loss { EXPIRED, HELD }

    fun decide(
        ownerUserId: Long?,
        requesterUserId: Long,
        policy: DiscountPolicy?,
        finalOrderAmount: Long,
    ): Decision {
        if (ownerUserId != requesterUserId || policy == null) {
            return Decision.CouponNotFound
        }
        if (!policy.meetsMinimum(finalOrderAmount)) {
            return Decision.MinimumNotMet
        }
        return Decision.Reserve(policy.discountFor(finalOrderAmount))
    }

    fun lossReason(status: UserCouponStatus): Loss {
        if (status == UserCouponStatus.ISSUED) {
            return Loss.EXPIRED
        }
        return Loss.HELD
    }
}
