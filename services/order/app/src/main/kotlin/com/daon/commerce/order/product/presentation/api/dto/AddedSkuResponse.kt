package com.daon.commerce.order.product.presentation.api.dto

import com.daon.commerce.order.product.application.dto.AddedSkuResult

data class AddedSkuResponse(val skuId: Long, val version: Long) {
    companion object {
        fun from(result: AddedSkuResult): AddedSkuResponse {
            return AddedSkuResponse(
                skuId = result.skuId,
                version = result.version,
            )
        }
    }
}
