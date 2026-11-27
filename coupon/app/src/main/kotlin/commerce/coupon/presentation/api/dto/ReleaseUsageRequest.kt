package commerce.coupon.presentation.api.dto

import commerce.coupon.application.dto.ReleaseCommand

data class ReleaseUsageRequest(val reason: String, val seq: Int) {
    fun toCommand() = ReleaseCommand(reason, seq)
}
