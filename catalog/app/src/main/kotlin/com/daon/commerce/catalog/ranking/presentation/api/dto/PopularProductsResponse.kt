package com.daon.commerce.catalog.ranking.presentation.api.dto

import com.daon.commerce.catalog.ranking.application.dto.PopularProductsResult
import java.time.Instant

data class PopularProductsResponse(
    val asOf: Instant,
    val windowHours: Long,
    val stale: Boolean,
    val items: List<PopularProductResponse>,
) {
    companion object {
        fun from(result: PopularProductsResult): PopularProductsResponse {
            return PopularProductsResponse(
                asOf = result.builtAt,
                windowHours = result.windowHours,
                stale = result.stale,
                items = result.items.mapIndexed { index, product ->
                    PopularProductResponse.from(rank = index + 1, product = product)
                },
            )
        }
    }
}
