package com.daon.commerce.coupon.usage.presentation.api.dto

import com.daon.commerce.coupon.usage.application.dto.RestoreUsageCommand
import com.daon.commerce.coupon.usage.domain.CancelFault
import com.fasterxml.jackson.annotation.JsonProperty
import java.time.Instant

data class RestoreUsageRequest(
    val cancelCompletedAt: Instant,
    val fault: CancelFault,
    @JsonProperty("seq")
    val sequence: Int,
) {
    fun toCommand(usageId: String): RestoreUsageCommand {
        return RestoreUsageCommand(
            usageId = usageId,
            cancelCompletedAt = cancelCompletedAt,
            fault = fault,
            sequence = sequence,
        )
    }
}
