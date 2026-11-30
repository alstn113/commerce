package com.commerce.catalog.search.application.dto

import com.commerce.catalog.search.domain.FallbackReason
import com.commerce.catalog.search.domain.SearchConfirmation
import com.commerce.catalog.search.domain.SearchNotice
import com.commerce.catalog.search.domain.SearchSort
import com.commerce.catalog.search.domain.SearchSource
import com.commerce.catalog.search.domain.SearchedProduct

data class SearchProductsResult(
    val items: List<SearchedProduct>,
    val nextCursor: String?,
    val source: SearchSource,
    val confirmation: SearchConfirmation,
    val appliedSort: SearchSort,
    val fallbackReason: FallbackReason?,
    val notice: SearchNotice?,
    val indexLagSeconds: Long?,
) {
    val degraded: Boolean
        get() {
            return source == SearchSource.DATABASE
        }
}
