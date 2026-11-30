package com.daon.commerce.display.viewing.application

import com.daon.commerce.display.viewing.domain.ProductCard

interface ProductCardReader {
    fun lookup(productIds: List<Long>): List<ProductCard>
}
