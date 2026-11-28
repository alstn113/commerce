package com.daon.commerce.order.ordering.application.dto

data class OrderLine(
    val skuId: Long,
    val productId: Long,
    val name: String,
    val optionSummary: String,
    val price: Long,
    val quantity: Int,
)
