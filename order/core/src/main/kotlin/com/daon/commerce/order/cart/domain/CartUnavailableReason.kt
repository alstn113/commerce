package com.daon.commerce.order.cart.domain

import com.daon.commerce.order.product.domain.ProductStatus
import com.daon.commerce.order.product.domain.Sku
import com.daon.commerce.order.product.domain.SkuStatus

enum class CartUnavailableReason {
    PRODUCT_DELETED,
    PRODUCT_SUSPENDED,
    SKU_DELETED,
    SKU_SUSPENDED,
    OUT_OF_STOCK,
    ;

    companion object {
        fun of(sku: Sku, quantity: Int): CartUnavailableReason? {
            return when {
                sku.productStatus == ProductStatus.DELETED -> PRODUCT_DELETED
                sku.productStatus == ProductStatus.SUSPENDED -> PRODUCT_SUSPENDED
                sku.status == SkuStatus.DELETED -> SKU_DELETED
                sku.status == SkuStatus.SUSPENDED -> SKU_SUSPENDED
                sku.stock < quantity -> OUT_OF_STOCK
                else -> null
            }
        }
    }
}
