package com.daon.commerce.order.product.application.dto

import com.daon.commerce.order.product.domain.ProductStatus

data class ChangeProductCommand(
    val productId: Long,
    val expectedVersion: Long? = null,
    val name: String? = null,
    val category: String? = null,
    val price: Long? = null,
    val status: ProductStatus? = null,
)
