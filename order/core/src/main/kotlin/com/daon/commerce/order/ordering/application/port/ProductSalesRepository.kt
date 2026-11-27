package com.daon.commerce.order.ordering.application.port

import com.daon.commerce.order.ordering.application.dto.ProductSaleResult
import com.daon.commerce.order.ordering.application.dto.ProductSalesPageResult
import com.daon.commerce.order.ordering.domain.ProductSalesCursor
import java.time.Instant

interface ProductSalesRepository {
    fun findSalesPage(
        from: Instant,
        to: Instant,
        cursor: ProductSalesCursor?,
        pageOrders: Int,
    ): ProductSalesPageResult

    fun findTopSales(
        from: Instant,
        to: Instant,
        limit: Int,
    ): List<ProductSaleResult>
}
