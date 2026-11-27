package commerce.coupon.presentation.api.dto

import commerce.coupon.application.dto.ConfirmCommand

data class ConfirmUsageRequest(val discountAmount: Long, val seq: Int) {
    fun toCommand() = ConfirmCommand(discountAmount, seq)
}
