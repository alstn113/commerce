package com.commerce.order.checkout.presentation.api.dto

import com.commerce.order.checkout.application.dto.CheckoutItemResult

data class CheckoutItemResponse(
    val skuId: Long,
    val name: String,
    val optionSummary: String,
    val unitPrice: Long,
    val quantity: Int,
    val lineAmount: Long,
    val currentUnitPrice: Long?,
    val priceChanged: Boolean,
    val purchasable: Boolean,
) {
    companion object {
        fun from(result: CheckoutItemResult): CheckoutItemResponse {
            return CheckoutItemResponse(
                skuId = result.skuId,
                name = result.name,
                optionSummary = result.optionSummary,
                unitPrice = result.unitPrice,
                quantity = result.quantity,
                lineAmount = result.lineAmount,
                currentUnitPrice = result.currentUnitPrice,
                priceChanged = result.priceChanged,
                purchasable = result.purchasable,
            )
        }
    }
}
