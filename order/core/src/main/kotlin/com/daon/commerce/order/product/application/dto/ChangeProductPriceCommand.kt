package com.daon.commerce.order.product.application.dto

data class ChangeProductPriceCommand(
    val productId: Long,
    val price: Long,
)
