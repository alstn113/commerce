package com.commerce.order.ordering.application.dto

data class OrderItemUnitResult(
    val unitId: Long,
    val orderItemId: Long,
    val unitPrice: Long,
    val discount: Long,
    val amountAfterDiscount: Long,
    val canceled: Boolean,
)
