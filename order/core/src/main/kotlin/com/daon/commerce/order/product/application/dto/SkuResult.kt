package com.daon.commerce.order.product.application.dto

import com.daon.commerce.order.product.domain.Sku
import com.daon.commerce.order.product.domain.SkuStatus

data class SkuResult(
    val skuId: Long,
    val firstOptionValue: String,
    val secondOptionValue: String,
    val price: Long,
    val stock: Int,
    val status: SkuStatus,
) {
    companion object {
        fun from(sku: Sku): SkuResult {
            return SkuResult(
                skuId = sku.id,
                firstOptionValue = sku.firstOptionValue,
                secondOptionValue = sku.secondOptionValue,
                price = sku.price,
                stock = sku.stock,
                status = sku.status,
            )
        }
    }
}
