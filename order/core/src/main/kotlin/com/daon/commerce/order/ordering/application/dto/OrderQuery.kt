package com.daon.commerce.order.ordering.application.dto

data class OrderQuery(
    val orderId: Long,
    val userId: Long? = null,
)
