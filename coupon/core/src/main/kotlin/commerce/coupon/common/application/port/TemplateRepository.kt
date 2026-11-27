package commerce.coupon.common.application.port

import commerce.coupon.common.application.dto.FirstComeEvent
import commerce.coupon.common.domain.CouponTemplate
import commerce.coupon.common.domain.DiscountPolicy
import java.time.Instant

interface TemplateRepository {
    fun create(
        name: String,
        discountPolicy: DiscountPolicy,
        maxIssueCount: Int,
        validDays: Int,
        firstCome: Boolean,
        createdAt: Instant,
        waitingRoom: Boolean = false,
    ): Long

    fun tryIncrementIssueCountWithinLimit(templateId: Long): Boolean

    fun openFirstComeEvents(now: Instant): List<FirstComeEvent>

    fun issueCountWithoutLock(templateId: Long): Int?

    fun lockIssueCount(templateId: Long): Int?

    fun find(templateId: Long): CouponTemplate

    fun incrementIssueCount(templateId: Long)
}
