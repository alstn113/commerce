package com.daon.commerce.order.product.application.dto

data class ScanProductsQuery(
    val afterId: Long,
    val size: Int,
)
