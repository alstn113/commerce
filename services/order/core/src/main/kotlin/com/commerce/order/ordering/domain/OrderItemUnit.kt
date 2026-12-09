package com.commerce.order.ordering.domain

data class OrderItemUnit(
    val id: Long,
    val orderItemId: Long,
    val productId: Long,
    val skuId: Long,
    val price: Long,
    val amountAfterDiscount: Long,
)
