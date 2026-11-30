package com.daon.commerce.order.product.presentation.api

import com.daon.commerce.order.config.ApiOnly
import com.daon.commerce.order.product.application.LookupProductsService
import com.daon.commerce.order.product.application.ScanProductsService
import com.daon.commerce.order.product.application.SearchProductsByDatabaseService
import com.daon.commerce.order.product.presentation.api.dto.InternalProductLookupParams
import com.daon.commerce.order.product.presentation.api.dto.InternalProductScanParams
import com.daon.commerce.order.product.presentation.api.dto.InternalProductScanResponse
import com.daon.commerce.order.product.presentation.api.dto.InternalProductSearchParams
import com.daon.commerce.order.product.presentation.api.dto.InternalProductSearchResponse
import com.daon.commerce.order.product.presentation.api.dto.InternalProductsResponse
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class InternalProductController(
    private val lookupProductsService: LookupProductsService,
    private val scanProductsService: ScanProductsService,
    private val searchProductsByDatabaseService: SearchProductsByDatabaseService,
) {
    @GetMapping("/internal/products")
    fun lookup(@Valid params: InternalProductLookupParams): InternalProductsResponse {
        val query = params.toQuery()
        val result = lookupProductsService(query)
        return InternalProductsResponse.from(result)
    }

    @GetMapping("/internal/products/scan")
    fun scan(@Valid params: InternalProductScanParams): InternalProductScanResponse {
        val query = params.toQuery()
        val result = scanProductsService(query)
        return InternalProductScanResponse.from(result)
    }

    @GetMapping("/internal/products/search")
    fun search(@Valid params: InternalProductSearchParams): InternalProductSearchResponse {
        val query = params.toQuery()
        val result = searchProductsByDatabaseService(query)
        return InternalProductSearchResponse.from(result)
    }
}
