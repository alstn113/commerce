package com.commerce.order.ordering.application

import com.commerce.order.ordering.application.dto.ProductSaleResult
import com.commerce.order.ordering.application.dto.ProductSalesPageResult
import com.commerce.order.ordering.domain.ProductSalesCursor
import java.time.Instant

interface ProductSalesRepository {
    fun findSalesPage(
        from: Instant,
        to: Instant,
        cursor: ProductSalesCursor?,
        pageOrders: Int,
    ): ProductSalesPageResult

    fun findTopSales(from: Instant, to: Instant, limit: Int): List<ProductSaleResult>
}
