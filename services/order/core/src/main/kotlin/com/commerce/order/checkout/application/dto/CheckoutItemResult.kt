package com.commerce.order.checkout.application.dto

data class CheckoutItemResult(
    val skuId: Long,
    val name: String,
    val optionSummary: String,
    val unitPrice: Long,
    val quantity: Int,
    val lineAmount: Long,
    val currentUnitPrice: Long?,
    val priceChanged: Boolean,
    val purchasable: Boolean,
)
