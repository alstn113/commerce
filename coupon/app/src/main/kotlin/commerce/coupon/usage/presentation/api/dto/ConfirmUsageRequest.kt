package commerce.coupon.usage.presentation.api.dto

import com.fasterxml.jackson.annotation.JsonProperty
import commerce.coupon.usage.application.dto.ConfirmUsageCommand

data class ConfirmUsageRequest(
    val discountAmount: Long,
    @JsonProperty("seq")
    val sequence: Int,
) {
    fun toCommand(usageId: String): ConfirmUsageCommand {
        return ConfirmUsageCommand(usageId = usageId, discountAmount = discountAmount, sequence = sequence)
    }
}
