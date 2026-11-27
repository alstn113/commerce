package commerce.coupon.usage.presentation.api.dto

import commerce.coupon.usage.application.dto.ConfirmCommand

data class ConfirmUsageRequest(val discountAmount: Long, val seq: Int) {
    fun toCommand() = ConfirmCommand(discountAmount, seq)
}
