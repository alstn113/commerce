package com.daon.commerce.order.product.domain

data class ProductChange(
    val name: String? = null,
    val category: String? = null,
    val optionNames: List<String>? = null,
    val status: ProductStatus? = null,
)
