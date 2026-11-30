package com.commerce.catalog.search.application

import com.commerce.catalog.search.domain.SearchCandidate
import com.commerce.catalog.search.domain.SearchCriteria
import com.commerce.catalog.search.domain.SearchCursor

interface ProductSearcher {
    fun search(criteria: SearchCriteria, after: SearchCursor?, limit: Int): List<SearchCandidate>
}
