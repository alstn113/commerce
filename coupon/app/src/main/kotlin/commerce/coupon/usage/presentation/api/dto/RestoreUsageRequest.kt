package commerce.coupon.usage.presentation.api.dto

import commerce.coupon.usage.application.dto.RestoreCommand
import java.time.Instant

data class RestoreUsageRequest(val cancelCompletedAt: Instant, val fault: String, val seq: Int) {
    fun toCommand() = RestoreCommand(cancelCompletedAt = cancelCompletedAt, fault = fault, seq = seq)
}
