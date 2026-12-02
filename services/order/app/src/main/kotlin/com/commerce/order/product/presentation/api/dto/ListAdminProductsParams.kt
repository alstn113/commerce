package com.commerce.order.product.presentation.api.dto

import com.commerce.order.product.application.dto.ListAdminProductsQuery
import com.commerce.order.product.domain.ProductStatus
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Positive

data class ListAdminProductsParams(
    @field:Pattern(regexp = "ON_SALE|SUSPENDED")
    val status: String?,
    @field:Positive
    val before: Long?,
    @field:Min(1)
    @field:Max(ListProductsParams.MAX_SIZE)
    val size: Int?,
) {
    fun toQuery(): ListAdminProductsQuery {
        return ListAdminProductsQuery(
            status = status?.let(ProductStatus::valueOf),
            before = before,
            size = size ?: DEFAULT_SIZE,
        )
    }

    companion object {
        private const val DEFAULT_SIZE = 20
    }
}
