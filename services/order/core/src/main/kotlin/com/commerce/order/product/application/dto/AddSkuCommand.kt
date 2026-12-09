package com.commerce.order.product.application.dto

data class AddSkuCommand(
    val productId: Long,
    val price: Long,
    val availableQuantity: Int,
    val expectedVersion: Long? = null,
    val firstOptionValue: String? = null,
    val secondOptionValue: String? = null,
)
