package com.commerce.coupon.usage.presentation.api.dto

import com.commerce.coupon.usage.application.dto.CalculatedDiscountResult

data class CalculatedDiscountsResponse(val coupons: List<CalculatedDiscountResponse>) {
    companion object {
        fun from(results: List<CalculatedDiscountResult>): CalculatedDiscountsResponse {
            return CalculatedDiscountsResponse(results.map { result -> CalculatedDiscountResponse.from(result) })
        }
    }
}
