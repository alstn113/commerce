package com.commerce.catalog.search.domain

import com.commerce.catalog.common.domain.ProductStatus

data class ProductSnapshot(
    val productId: Long,
    val name: String,
    val category: String,
    val price: Long,
    val stock: Long,
    val status: ProductStatus,
) {
    val isPurchasable: Boolean
        get() {
            return status == ProductStatus.ON_SALE && stock > 0
        }
}
