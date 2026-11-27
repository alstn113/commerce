package com.daon.commerce.order.product.domain

data class ProductChange(
    val name: String? = null,
    val category: String? = null,
    val price: Long? = null,
    val status: ProductStatus? = null,
)
