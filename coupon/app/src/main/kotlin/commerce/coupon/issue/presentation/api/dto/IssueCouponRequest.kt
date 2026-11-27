package commerce.coupon.issue.presentation.api.dto

import commerce.coupon.issue.application.dto.IssueCouponCommand

data class IssueCouponRequest(val userId: Long) {
    fun toCommand(templateId: Long): IssueCouponCommand {
        return IssueCouponCommand(templateId = templateId, userId = userId)
    }
}
