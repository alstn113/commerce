package com.daon.commerce.order.cart.application.dto

data class AddCartItemCommand(
    val userId: Long,
    val productId: Long,
    val quantity: Int,
)
