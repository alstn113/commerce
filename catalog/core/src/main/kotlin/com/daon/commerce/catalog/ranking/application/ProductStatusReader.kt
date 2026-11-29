package com.daon.commerce.catalog.ranking.application

import com.daon.commerce.catalog.ranking.domain.ProductStatusSnapshot

interface ProductStatusReader {
    fun lookup(productIds: List<Long>): List<ProductStatusSnapshot>
}
