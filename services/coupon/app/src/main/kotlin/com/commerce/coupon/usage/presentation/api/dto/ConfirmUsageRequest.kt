package com.commerce.coupon.usage.presentation.api.dto

import com.commerce.coupon.usage.application.dto.ConfirmUsageCommand
import com.fasterxml.jackson.annotation.JsonProperty

data class ConfirmUsageRequest(
    val discountAmount: Long,
    @JsonProperty("seq")
    val sequence: Int,
) {
    fun toCommand(usageId: String): ConfirmUsageCommand {
        return ConfirmUsageCommand(usageId = usageId, discountAmount = discountAmount, sequence = sequence)
    }
}
