package com.commerce.catalog.ranking.application

import com.commerce.catalog.ranking.domain.ProductSalesPage
import java.time.Instant

interface ProductSalesReader {
    fun fetchPage(
        from: Instant,
        to: Instant,
        cursor: String?,
        pageOrders: Int,
    ): ProductSalesPage
}
