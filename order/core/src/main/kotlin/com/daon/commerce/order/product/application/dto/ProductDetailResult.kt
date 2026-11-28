package com.daon.commerce.order.product.application.dto

data class ProductDetailResult(
    val product: ProductResult,
    val optionNames: List<String>,
    val skus: List<ProductSkuResult>,
)
