package com.daon.commerce.order.ordering.application.dto

data class OrderUnitResult(
    val unitId: Long,
    val itemId: Long,
    val unitPrice: Long,
    val discount: Long,
    val paid: Long,
    val canceled: Boolean,
)
