package com.commerce.catalog.search.presentation.api

import com.commerce.catalog.config.ApiOnly
import com.commerce.catalog.search.application.SearchProductsService
import com.commerce.catalog.search.presentation.api.dto.SearchParams
import com.commerce.catalog.search.presentation.api.dto.SearchResponse
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class SearchController(private val searchProductsService: SearchProductsService) {
    @GetMapping("/api/v1/catalog/search")
    fun search(@Valid params: SearchParams): ResponseEntity<SearchResponse> {
        val query = params.toQuery()
        val result = searchProductsService(query)
        val response = SearchResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }
}
