package com.daon.commerce.catalog.search.application

import com.daon.commerce.catalog.search.domain.SearchCandidate
import com.daon.commerce.catalog.search.domain.SearchCriteria
import com.daon.commerce.catalog.search.domain.SearchCursor

interface ProductSearcher {
    fun search(criteria: SearchCriteria, after: SearchCursor?, limit: Int): List<SearchCandidate>
}
