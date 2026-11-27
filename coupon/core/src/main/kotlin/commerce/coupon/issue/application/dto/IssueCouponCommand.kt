package commerce.coupon.issue.application.dto

data class IssueCouponCommand(
    val templateId: Long,
    val userId: Long,
)
