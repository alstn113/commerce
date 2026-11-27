package commerce.coupon.usage.presentation.api.dto

import commerce.coupon.usage.application.dto.ReleaseCommand

data class ReleaseUsageRequest(val reason: String, val seq: Int) {
    fun toCommand() = ReleaseCommand(reason, seq)
}
