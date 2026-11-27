package com.daon.commerce.catalog.ranking.application.port

import com.daon.commerce.catalog.ranking.domain.ProductStatusSnapshot

interface ProductStatusPort {
    fun lookup(productIds: List<Long>): List<ProductStatusSnapshot>
}
