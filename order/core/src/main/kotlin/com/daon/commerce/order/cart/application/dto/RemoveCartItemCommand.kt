package com.daon.commerce.order.cart.application.dto

data class RemoveCartItemCommand(
    val userId: Long,
    val productId: Long,
)
