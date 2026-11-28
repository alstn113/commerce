package com.daon.commerce.order.ordering.domain

data class OrderUnit(
    val id: Long,
    val itemId: Long,
    val productId: Long,
    val skuId: Long,
    val price: Long,
    val paid: Long,
)
