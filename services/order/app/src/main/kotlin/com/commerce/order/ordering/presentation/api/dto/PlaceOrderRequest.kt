package com.commerce.order.ordering.presentation.api.dto

import com.commerce.order.ordering.application.dto.PlaceOrderCommand

data class PlaceOrderRequest(val skuIds: List<Long>) {
    fun toCommand(userId: Long): PlaceOrderCommand {
        return PlaceOrderCommand(
            userId = userId,
            skuIds = skuIds.toSet(),
        )
    }
}
