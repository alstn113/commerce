package com.daon.commerce.order.product.presentation.api.dto

import com.daon.commerce.order.product.application.dto.ListProductsQuery
import com.daon.commerce.order.product.domain.Product
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.Size

data class ListProductsParams(
    @field:Size(max = Product.MAX_CATEGORY_LENGTH)
    val category: String?,
    @field:Positive
    val before: Long?,
    @field:Min(1)
    @field:Max(MAX_SIZE)
    val size: Int?,
) {
    fun toQuery(): ListProductsQuery {
        return ListProductsQuery(
            category = category,
            before = before,
            size = size ?: DEFAULT_SIZE,
        )
    }

    companion object {
        const val MAX_SIZE = 50L
        private const val DEFAULT_SIZE = 20
    }
}
