package com.daon.commerce.order.ordering.presentation.api.dto

import com.daon.commerce.order.ordering.application.dto.OrderItemResult

data class OrderItemResponse(
    val itemId: Long,
    val productId: Long,
    val productName: String,
    val unitPrice: Long,
    val quantity: Int,
) {
    companion object {
        fun from(result: OrderItemResult): OrderItemResponse {
            return OrderItemResponse(
                itemId = result.itemId,
                productId = result.productId,
                productName = result.productName,
                unitPrice = result.unitPrice,
                quantity = result.quantity,
            )
        }
    }
}
