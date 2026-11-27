package com.daon.commerce.order.product.presentation.api.dto

import com.daon.commerce.order.product.application.dto.ScanProductsQuery
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min

data class InternalProductScanParams(
    @field:Min(0)
    val afterId: Long?,
    @field:Min(1)
    @field:Max(MAX_SIZE)
    val size: Int?,
) {
    fun toQuery(): ScanProductsQuery {
        return ScanProductsQuery(
            afterId = afterId ?: 0,
            size = size ?: DEFAULT_SIZE,
        )
    }

    companion object {
        const val MAX_SIZE = 2_000L
        private const val DEFAULT_SIZE = 1_000
    }
}
