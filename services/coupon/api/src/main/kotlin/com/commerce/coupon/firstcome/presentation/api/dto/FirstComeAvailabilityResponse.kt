package com.commerce.coupon.firstcome.presentation.api.dto

data class FirstComeAvailabilityResponse(val remainingSlots: Int?) {
    companion object {
        fun from(remainingSlots: Int?): FirstComeAvailabilityResponse {
            return FirstComeAvailabilityResponse(remainingSlots)
        }
    }
}
