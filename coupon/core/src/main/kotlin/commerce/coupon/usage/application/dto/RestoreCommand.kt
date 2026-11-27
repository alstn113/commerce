package commerce.coupon.usage.application.dto

import java.time.Instant

data class RestoreCommand(val cancelCompletedAt: Instant, val fault: String, val seq: Int)
