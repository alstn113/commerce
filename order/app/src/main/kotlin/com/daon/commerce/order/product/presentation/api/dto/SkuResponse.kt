package com.daon.commerce.order.product.presentation.api.dto

import com.daon.commerce.order.product.application.dto.SkuResult
import com.daon.commerce.order.product.domain.SkuStatus

data class SkuResponse(
    val skuId: Long,
    val firstOptionValue: String,
    val secondOptionValue: String,
    val price: Long,
    val stock: Int,
    val status: SkuStatus,
) {
    companion object {
        fun from(result: SkuResult): SkuResponse {
            return SkuResponse(
                skuId = result.skuId,
                firstOptionValue = result.firstOptionValue,
                secondOptionValue = result.secondOptionValue,
                price = result.price,
                stock = result.stock,
                status = result.status,
            )
        }
    }
}
