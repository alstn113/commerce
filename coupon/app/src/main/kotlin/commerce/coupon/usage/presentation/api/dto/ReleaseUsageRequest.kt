package commerce.coupon.usage.presentation.api.dto

import com.fasterxml.jackson.annotation.JsonProperty
import commerce.coupon.usage.application.dto.ReleaseUsageCommand
import commerce.coupon.usage.domain.ReleaseReason

data class ReleaseUsageRequest(
    val reason: ReleaseReason,
    @JsonProperty("seq")
    val sequence: Int,
) {
    fun toCommand(usageId: String): ReleaseUsageCommand {
        return ReleaseUsageCommand(usageId = usageId, reason = reason, sequence = sequence)
    }
}
