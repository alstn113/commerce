package com.daon.commerce.catalog.search.presentation.api

import com.daon.commerce.catalog.config.ApiOnly
import com.daon.commerce.catalog.search.application.SearchProductsService
import com.daon.commerce.catalog.search.presentation.api.dto.SearchParams
import com.daon.commerce.catalog.search.presentation.api.dto.SearchResponse
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class SearchController(private val searchProductsService: SearchProductsService) {
    @GetMapping("/catalog/search")
    fun search(@Valid params: SearchParams): SearchResponse {
        val query = params.toQuery()
        val result = searchProductsService(query)
        return SearchResponse.from(result)
    }
}
