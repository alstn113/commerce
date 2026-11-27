package commerce.coupon.issue.domain.service

import commerce.coupon.common.domain.CouponTemplate

object CouponIssuePolicy {
    sealed interface Decision {
        data object Issue : Decision

        data object FirstComeOnly : Decision

        data class AlreadyIssued(val userCouponId: Long) : Decision

        data object SoldOut : Decision
    }

    fun decide(
        template: CouponTemplate,
        issueCount: Int,
        existingCouponId: Long?,
    ): Decision {
        if (template.firstCome) {
            return Decision.FirstComeOnly
        }
        if (existingCouponId != null) {
            return Decision.AlreadyIssued(existingCouponId)
        }
        if (issueCount >= template.maxIssueCount) {
            return Decision.SoldOut
        }
        return Decision.Issue
    }
}
