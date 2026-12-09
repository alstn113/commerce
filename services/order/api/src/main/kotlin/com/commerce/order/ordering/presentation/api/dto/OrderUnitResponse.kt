package com.commerce.order.ordering.presentation.api.dto

import com.commerce.order.ordering.application.dto.OrderItemUnitResult

data class OrderUnitResponse(
    val unitId: Long,
    val itemId: Long,
    val unitPrice: Long,
    val discount: Long,
    val paid: Long,
    val canceled: Boolean,
) {
    companion object {
        fun from(result: OrderItemUnitResult): OrderUnitResponse {
            return OrderUnitResponse(
                unitId = result.unitId,
                itemId = result.orderItemId,
                unitPrice = result.unitPrice,
                discount = result.discount,
                paid = result.amountAfterDiscount,
                canceled = result.canceled,
            )
        }
    }
}
