package com.daon.commerce.catalog.search.application

import com.daon.commerce.catalog.search.domain.FallbackPage
import com.daon.commerce.catalog.search.domain.SearchCriteria

interface ProductFallbackSearcher {
    fun search(criteria: SearchCriteria, before: Long?, size: Int): FallbackPage
}
