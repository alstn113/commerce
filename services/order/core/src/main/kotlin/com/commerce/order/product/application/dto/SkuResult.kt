package com.commerce.order.product.application.dto

import com.commerce.order.product.domain.Sku
import com.commerce.order.product.domain.SkuStatus

data class SkuResult(
    val skuId: Long,
    val firstOptionValue: String,
    val secondOptionValue: String,
    val price: Long,
    val availableQuantity: Long,
    val status: SkuStatus,
) {
    companion object {
        fun from(sku: Sku): SkuResult {
            return SkuResult(
                skuId = sku.id,
                firstOptionValue = sku.firstOptionValue,
                secondOptionValue = sku.secondOptionValue,
                price = sku.price,
                availableQuantity = sku.availableQuantity,
                status = sku.status,
            )
        }
    }
}
