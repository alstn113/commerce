package com.daon.commerce.catalog.indexing.application.port

import com.daon.commerce.catalog.indexing.domain.ProductScanPage

interface ProductScanPort {
    fun scan(
        afterId: Long,
        size: Int,
    ): ProductScanPage
}
