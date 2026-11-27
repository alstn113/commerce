package com.daon.commerce.catalog.ranking.application.port

import com.daon.commerce.catalog.ranking.domain.ProductSalesPage
import java.time.Instant

interface ProductSalesPort {
    fun fetchPage(
        from: Instant,
        to: Instant,
        cursor: String?,
        pageOrders: Int,
    ): ProductSalesPage
}
