package com.daon.commerce.order.ordering.presentation.api.dto

import com.daon.commerce.order.ordering.application.dto.OrderItemResult

data class OrderItemResponse(
    val itemId: Long,
    val skuId: Long,
    val productId: Long,
    val productName: String,
    val optionSummary: String,
    val unitPrice: Long,
    val quantity: Int,
) {
    companion object {
        fun from(result: OrderItemResult): OrderItemResponse {
            return OrderItemResponse(
                itemId = result.itemId,
                skuId = result.skuId,
                productId = result.productId,
                productName = result.productName,
                optionSummary = result.optionSummary,
                unitPrice = result.unitPrice,
                quantity = result.quantity,
            )
        }
    }
}
