package com.daon.commerce.catalog.search.application.port

import com.daon.commerce.catalog.search.domain.FallbackPage
import com.daon.commerce.catalog.search.domain.SearchCriteria

interface ProductFallbackSearchPort {
    fun search(
        criteria: SearchCriteria,
        before: Long?,
        size: Int,
    ): FallbackPage
}
