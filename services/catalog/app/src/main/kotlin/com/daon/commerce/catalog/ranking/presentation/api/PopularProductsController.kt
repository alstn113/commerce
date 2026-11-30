package com.daon.commerce.catalog.ranking.presentation.api

import com.daon.commerce.catalog.config.ApiOnly
import com.daon.commerce.catalog.ranking.application.GetPopularProductsService
import com.daon.commerce.catalog.ranking.presentation.api.dto.PopularParams
import com.daon.commerce.catalog.ranking.presentation.api.dto.PopularProductsResponse
import jakarta.validation.Valid
import org.springframework.http.CacheControl
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Duration

@RestController
@ApiOnly
class PopularProductsController(private val getPopularProductsService: GetPopularProductsService) {
    @GetMapping("/catalog/popular")
    fun popular(@Valid params: PopularParams): ResponseEntity<PopularProductsResponse> {
        val query = params.toQuery()
        val result = getPopularProductsService(query)
        val maxAge = minOf(MAX_AGE, result.servableFor).coerceAtLeast(Duration.ZERO)
        val cacheControl = CacheControl
            .maxAge(maxAge)
            .cachePublic()
        val eTag = "${result.builtAt.toEpochMilli()}-${query.limit}"
        val response = PopularProductsResponse.from(result)
        return ResponseEntity
            .ok()
            .cacheControl(cacheControl)
            .eTag(eTag)
            .body(response)
    }

    companion object {
        private val MAX_AGE: Duration = Duration.ofSeconds(5)
    }
}
