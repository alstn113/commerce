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
        return InternalProductsResponse.from(lookupProductsService(params.toQuery()))
    }

    @GetMapping("/internal/products/scan")
    fun scan(@Valid params: InternalProductScanParams): InternalProductScanResponse {
        return InternalProductScanResponse.from(scanProductsService(params.toQuery()))
    }

    @GetMapping("/internal/products/search")
    fun search(@Valid params: InternalProductSearchParams): InternalProductSearchResponse {
        return InternalProductSearchResponse.from(searchProductsByDatabaseService(params.toQuery()))
    }
}
