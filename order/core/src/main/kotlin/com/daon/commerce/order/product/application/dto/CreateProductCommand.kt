package com.daon.commerce.order.product.application.dto

import com.daon.commerce.order.product.domain.Product

data class CreateProductCommand(
    val name: String,
    val price: Long,
    val stock: Int,
    val category: String = Product.DEFAULT_CATEGORY,
)
