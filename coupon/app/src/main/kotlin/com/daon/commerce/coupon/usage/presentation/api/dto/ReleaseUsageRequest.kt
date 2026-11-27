package com.daon.commerce.coupon.usage.presentation.api.dto

import com.daon.commerce.coupon.usage.application.dto.ReleaseUsageCommand
import com.daon.commerce.coupon.usage.domain.ReleaseReason
import com.fasterxml.jackson.annotation.JsonProperty

data class ReleaseUsageRequest(
    val reason: ReleaseReason,
    @JsonProperty("seq")
    val sequence: Int,
) {
    fun toCommand(usageId: String): ReleaseUsageCommand {
        return ReleaseUsageCommand(usageId = usageId, reason = reason, sequence = sequence)
    }
}
