package com.commerce.catalog.search.application

import com.commerce.catalog.search.domain.ProductSnapshot

interface ProductConfirmer {
    fun confirm(productIds: List<Long>): List<ProductSnapshot>
}
