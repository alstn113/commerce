package com.daon.commerce.catalog.search.application.port

import com.daon.commerce.catalog.search.domain.ProductSnapshot

interface ProductConfirmationPort {
    fun confirm(productIds: List<Long>): List<ProductSnapshot>
}
