package com.daon.commerce.order.product.presentation.api

import com.daon.commerce.order.config.ApiOnly
import com.daon.commerce.order.product.application.LookupDisplayProductsService
import com.daon.commerce.order.product.presentation.api.dto.InternalDisplayProductLookupParams
import com.daon.commerce.order.product.presentation.api.dto.InternalDisplayProductsResponse
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class InternalDisplayProductController(private val lookupDisplayProductsService: LookupDisplayProductsService) {
    @GetMapping("/internal/display/products")
    fun lookup(@Valid params: InternalDisplayProductLookupParams): InternalDisplayProductsResponse {
        val query = params.toQuery()
        val result = lookupDisplayProductsService(query)
        return InternalDisplayProductsResponse.from(result)
    }
}
