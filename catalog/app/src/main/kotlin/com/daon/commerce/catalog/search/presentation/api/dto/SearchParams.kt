package com.daon.commerce.catalog.search.presentation.api.dto

import com.daon.commerce.catalog.search.application.dto.SearchProductsQuery
import com.daon.commerce.catalog.search.domain.SearchSort
import jakarta.validation.constraints.AssertTrue
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.PositiveOrZero
import jakarta.validation.constraints.Size
import org.springframework.web.bind.annotation.BindParam

data class SearchParams(
    @BindParam("q")
    @field:Size(max = MAX_KEYWORD_LENGTH)
    @field:Pattern(regexp = "^[^\\p{Cntrl}]*$")
    val keyword: String?,
    @field:Pattern(regexp = "^[\\p{L}\\p{N}_-]{1,40}$")
    val category: String?,
    @field:PositiveOrZero
    @field:Max(MAX_PRICE)
    val minPrice: Long?,
    @field:PositiveOrZero
    @field:Max(MAX_PRICE)
    val maxPrice: Long?,
    val sort: SearchSort?,
    @field:Min(1)
    @field:Max(MAX_SIZE)
    val size: Int?,
    @field:Size(max = MAX_CURSOR_LENGTH)
    val cursor: String?,
) {
    @get:AssertTrue
    val priceRangeValid: Boolean
        get() {
            return minPrice == null || maxPrice == null || minPrice <= maxPrice
        }

    fun toQuery(): SearchProductsQuery {
        return SearchProductsQuery(
            keyword = keyword?.trim()?.takeIf { trimmed -> trimmed.isNotEmpty() },
            category = category,
            minPrice = minPrice,
            maxPrice = maxPrice,
            sort = sort ?: SearchSort.RELEVANCE,
            size = size ?: DEFAULT_SIZE,
            cursor = cursor,
        )
    }

    companion object {
        const val MAX_KEYWORD_LENGTH = 100
        const val MAX_PRICE = 10_000_000_000L
        const val MAX_SIZE = 50L
        const val MAX_CURSOR_LENGTH = 300
        const val DEFAULT_SIZE = 20
    }
}
