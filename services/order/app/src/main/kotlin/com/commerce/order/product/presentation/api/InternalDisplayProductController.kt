package com.commerce.order.product.presentation.api

import com.commerce.order.config.ApiOnly
import com.commerce.order.product.application.LookupDisplayProductsService
import com.commerce.order.product.presentation.api.dto.InternalDisplayProductLookupParams
import com.commerce.order.product.presentation.api.dto.InternalDisplayProductsResponse
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class InternalDisplayProductController(private val lookupDisplayProductsService: LookupDisplayProductsService) {
    @GetMapping("/internal/v1/display/products")
    fun lookup(@Valid params: InternalDisplayProductLookupParams): ResponseEntity<InternalDisplayProductsResponse> {
        val query = params.toQuery()
        val result = lookupDisplayProductsService(query)
        val response = InternalDisplayProductsResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }
}
