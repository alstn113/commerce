package com.commerce.catalog.indexing.domain

data class ProductEventRecord(val document: ProductDocument, val origin: ProductEventOrigin)
