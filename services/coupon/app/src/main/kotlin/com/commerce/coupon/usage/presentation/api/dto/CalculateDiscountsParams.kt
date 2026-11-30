package com.commerce.coupon.usage.presentation.api.dto

import com.commerce.coupon.usage.application.dto.CalculateDiscountsQuery
import jakarta.validation.constraints.Positive

data class CalculateDiscountsParams(
    @field:Positive
    val userId: Long,
    @field:Positive
    val orderAmount: Long,
) {
    fun toQuery(): CalculateDiscountsQuery {
        return CalculateDiscountsQuery(userId = userId, orderAmount = orderAmount)
    }
}
