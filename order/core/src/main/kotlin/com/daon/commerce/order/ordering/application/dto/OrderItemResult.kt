package com.daon.commerce.order.ordering.application.dto

data class OrderItemResult(
    val itemId: Long,
    val productId: Long,
    val productName: String,
    val unitPrice: Long,
    val quantity: Int,
)
