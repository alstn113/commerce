package com.daon.commerce.catalog.ranking.presentation.api.dto

import com.daon.commerce.catalog.ranking.application.dto.PopularProductsQuery
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min

data class PopularParams(
    @field:Min(1)
    @field:Max(PopularProductsQuery.MAX_LIMIT.toLong())
    val limit: Int? = null,
) {
    fun toQuery(): PopularProductsQuery {
        return PopularProductsQuery(limit = limit ?: PopularProductsQuery.DEFAULT_LIMIT)
    }
}
