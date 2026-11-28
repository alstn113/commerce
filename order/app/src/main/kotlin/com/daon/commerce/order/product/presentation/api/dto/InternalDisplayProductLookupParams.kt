package com.daon.commerce.order.product.presentation.api.dto

import com.daon.commerce.order.product.application.dto.LookupDisplayProductsQuery
import jakarta.validation.constraints.Size

data class InternalDisplayProductLookupParams(
    @field:Size(min = 1, max = MAX_IDS)
    val ids: List<Long>,
) {
    fun toQuery(): LookupDisplayProductsQuery {
        return LookupDisplayProductsQuery(ids)
    }

    companion object {
        const val MAX_IDS = 100
    }
}
