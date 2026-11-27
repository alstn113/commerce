package com.daon.commerce.order.product.presentation.api.dto

import com.daon.commerce.order.product.application.dto.LookupProductsQuery
import jakarta.validation.constraints.Size

data class InternalProductLookupParams(
    @field:Size(min = 1, max = MAX_IDS)
    val ids: List<Long>,
) {
    fun toQuery(): LookupProductsQuery {
        return LookupProductsQuery(ids)
    }

    companion object {
        const val MAX_IDS = 100
    }
}
