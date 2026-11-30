package com.daon.commerce.catalog.search.domain

import com.daon.commerce.catalog.common.domain.ProductStatus

data class ProductSnapshot(
    val productId: Long,
    val name: String,
    val category: String,
    val price: Long,
    val stock: Int,
    val status: ProductStatus,
) {
    val isPurchasable: Boolean
        get() {
            return status == ProductStatus.ON_SALE && stock > 0
        }
}
