package com.commerce.order.ordering.presentation.api.dto

import com.commerce.order.ordering.application.dto.ProductSalesQuery
import java.time.Instant

data class ProductSalesParams(
    val from: Instant,
    val to: Instant,
    val cursor: String?,
    val pageOrders: Int?,
) {
    fun toQuery(): ProductSalesQuery {
        return ProductSalesQuery(
            from = from,
            to = to,
            cursor = cursor,
            pageOrders = pageOrders,
        )
    }
}
