package com.commerce.catalog.ranking.domain

import com.commerce.catalog.common.domain.ProductStatus

data class ProductStatusSnapshot(
    val productId: Long,
    val status: ProductStatus,
    val name: String,
    val price: Long,
)
