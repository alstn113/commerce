package com.commerce.display.viewing.application

import com.commerce.display.viewing.domain.ProductCard

interface ProductCardReader {
    fun lookup(productIds: List<Long>): List<ProductCard>
}
