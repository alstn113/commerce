package com.commerce.catalog.search.application

import com.commerce.catalog.search.domain.FallbackPage
import com.commerce.catalog.search.domain.SearchCriteria

interface ProductFallbackSearcher {
    fun search(criteria: SearchCriteria, before: Long?, size: Int): FallbackPage
}
