package com.daon.commerce.order.product.infra.kafka.dto

import com.daon.commerce.order.product.domain.Sku
import com.daon.commerce.order.product.domain.SkuStatus

data class SkuMessage(
    val skuId: Long,
    val firstOptionValue: String,
    val secondOptionValue: String,
    val price: Long,
    val status: SkuStatus,
) {
    companion object {
        fun from(sku: Sku): SkuMessage {
            return SkuMessage(
                skuId = sku.id,
                firstOptionValue = sku.firstOptionValue,
                secondOptionValue = sku.secondOptionValue,
                price = sku.price,
                status = sku.status,
            )
        }
    }
}
