package com.commerce.catalog.search.application

import com.commerce.catalog.search.application.dto.FallbackSearchQuery
import com.commerce.catalog.search.domain.FallbackPage

interface ProductFallbackSearcher {
    fun search(query: FallbackSearchQuery): FallbackPage
}
