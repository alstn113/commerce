package com.daon.commerce.order.product.presentation.api.dto

import com.daon.commerce.order.product.application.dto.SearchProductsQuery
import com.daon.commerce.order.product.domain.Product
import com.daon.commerce.order.product.domain.ProductSearchStrategy
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.PositiveOrZero
import jakarta.validation.constraints.Size
import org.springframework.web.bind.annotation.BindParam

data class InternalProductSearchParams(
    @BindParam("q")
    @field:Size(min = MIN_KEYWORD_LENGTH, max = MAX_KEYWORD_LENGTH)
    val keyword: String,
    @field:Size(max = Product.MAX_CATEGORY_LENGTH)
    val category: String?,
    @field:PositiveOrZero
    val minPrice: Long?,
    @field:PositiveOrZero
    val maxPrice: Long?,
    @field:Positive
    val before: Long?,
    @field:Min(1)
    @field:Max(MAX_SIZE)
    val size: Int?,
    val strategy: ProductSearchStrategy?,
) {
    fun toQuery(): SearchProductsQuery {
        return SearchProductsQuery(
            keyword = keyword,
            strategy = strategy ?: ProductSearchStrategy.FULLTEXT,
            category = category,
            minPrice = minPrice,
            maxPrice = maxPrice,
            before = before,
            size = size ?: DEFAULT_SIZE,
        )
    }

    companion object {
        const val MIN_KEYWORD_LENGTH = 2
        const val MAX_KEYWORD_LENGTH = 100
        const val MAX_SIZE = 50L
        private const val DEFAULT_SIZE = 20
    }
}
