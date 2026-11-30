package com.commerce.catalog.ranking.application

import com.commerce.catalog.ranking.domain.ProductStatusSnapshot

interface ProductStatusReader {
    fun lookup(productIds: List<Long>): List<ProductStatusSnapshot>
}
