package com.daon.commerce.order.ordering.presentation.api.dto

import com.daon.commerce.order.ordering.application.dto.OrderUnitResult

data class OrderUnitResponse(
    val unitId: Long,
    val itemId: Long,
    val unitPrice: Long,
    val discount: Long,
    val paid: Long,
    val canceled: Boolean,
) {
    companion object {
        fun from(result: OrderUnitResult): OrderUnitResponse {
            return OrderUnitResponse(
                unitId = result.unitId,
                itemId = result.itemId,
                unitPrice = result.unitPrice,
                discount = result.discount,
                paid = result.paid,
                canceled = result.canceled,
            )
        }
    }
}
