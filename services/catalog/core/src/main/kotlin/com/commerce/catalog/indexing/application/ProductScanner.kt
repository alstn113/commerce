package com.commerce.catalog.indexing.application

import com.commerce.catalog.indexing.domain.ProductScanPage

interface ProductScanner {
    fun scan(afterId: Long, size: Int): ProductScanPage
}
