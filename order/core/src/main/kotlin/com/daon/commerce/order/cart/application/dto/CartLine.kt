package com.daon.commerce.order.cart.application.dto

data class CartLine(
    val skuId: Long,
    val productId: Long,
    val name: String,
    val optionSummary: String,
    val price: Long,
    val quantity: Int,
)
