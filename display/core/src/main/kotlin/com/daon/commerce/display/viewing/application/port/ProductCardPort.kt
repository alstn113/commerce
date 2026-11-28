package com.daon.commerce.display.viewing.application.port

import com.daon.commerce.display.viewing.domain.ProductCard

interface ProductCardPort {
    fun lookup(productIds: List<Long>): List<ProductCard>
}
