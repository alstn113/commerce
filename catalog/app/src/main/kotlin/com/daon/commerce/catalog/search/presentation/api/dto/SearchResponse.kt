package com.daon.commerce.catalog.search.presentation.api.dto

import com.daon.commerce.catalog.search.application.dto.SearchProductsResult
import com.daon.commerce.catalog.search.domain.FallbackReason
import com.daon.commerce.catalog.search.domain.SearchConfirmation
import com.daon.commerce.catalog.search.domain.SearchNotice
import com.daon.commerce.catalog.search.domain.SearchSort
import com.daon.commerce.catalog.search.domain.SearchSource

data class SearchResponse(
    val items: List<SearchedProductResponse>,
    val nextCursor: String?,
    val source: SearchSource,
    val degraded: Boolean,
    val confirmation: SearchConfirmation,
    val appliedSort: SearchSort,
    val fallbackReason: FallbackReason?,
    val notice: SearchNotice?,
    val indexLagSeconds: Long?,
) {
    companion object {
        fun from(result: SearchProductsResult): SearchResponse {
            return SearchResponse(
                items = result.items.map { item -> SearchedProductResponse.from(item) },
                nextCursor = result.nextCursor,
                source = result.source,
                degraded = result.degraded,
                confirmation = result.confirmation,
                appliedSort = result.appliedSort,
                fallbackReason = result.fallbackReason,
                notice = result.notice,
                indexLagSeconds = result.indexLagSeconds,
            )
        }
    }
}
