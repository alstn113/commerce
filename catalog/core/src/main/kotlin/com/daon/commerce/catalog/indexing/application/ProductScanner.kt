package com.daon.commerce.catalog.indexing.application

import com.daon.commerce.catalog.indexing.domain.ProductScanPage

interface ProductScanner {
    fun scan(afterId: Long, size: Int): ProductScanPage
}
