package com.daon.commerce.catalog.search.application

import com.daon.commerce.catalog.search.domain.ProductSnapshot

interface ProductConfirmer {
    fun confirm(productIds: List<Long>): List<ProductSnapshot>
}
