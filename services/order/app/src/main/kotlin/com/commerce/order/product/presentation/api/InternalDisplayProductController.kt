package com.commerce.order.product.presentation.api

import com.commerce.order.config.ApiOnly
import com.commerce.order.config.OpenApiConfig
import com.commerce.order.product.application.LookupDisplayProductsService
import com.commerce.order.product.presentation.api.dto.InternalDisplayProductLookupParams
import com.commerce.order.product.presentation.api.dto.InternalDisplayProductsResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@SecurityRequirement(name = OpenApiConfig.SERVICE_TOKEN)
@ApiOnly
class InternalDisplayProductController(private val lookupDisplayProductsService: LookupDisplayProductsService) {
    @Operation(summary = "전시용 상품 조회(display가 부름)")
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
