package com.commerce.catalog.search.domain

data class FallbackPage(val items: List<ProductSnapshot>, val nextBefore: Long?)
