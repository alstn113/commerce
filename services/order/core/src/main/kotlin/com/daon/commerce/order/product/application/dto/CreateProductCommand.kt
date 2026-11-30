package com.daon.commerce.order.product.application.dto

import com.daon.commerce.order.product.domain.Product

data class CreateProductCommand(
    val name: String,
    val skus: List<NewSku>,
    val category: String = Product.DEFAULT_CATEGORY,
    val optionNames: List<String> = emptyList(),
)
