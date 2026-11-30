package com.commerce.order.ordering.presentation.api

import com.commerce.order.config.ApiOnly
import com.commerce.order.config.OpenApiConfig
import com.commerce.order.ordering.application.ListProductSalesService
import com.commerce.order.ordering.application.ListTopProductSalesService
import com.commerce.order.ordering.presentation.api.dto.ProductSalesParams
import com.commerce.order.ordering.presentation.api.dto.ProductSalesResponse
import com.commerce.order.ordering.presentation.api.dto.TopProductSalesParams
import com.commerce.order.ordering.presentation.api.dto.TopProductSalesResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@SecurityRequirement(name = OpenApiConfig.SERVICE_TOKEN)
@ApiOnly
class InternalProductSalesController(
    private val listProductSalesService: ListProductSalesService,
    private val listTopProductSalesService: ListTopProductSalesService,
) {
    @Operation(summary = "상품별 판매 집계(catalog 랭킹 재구축)")
    @GetMapping("/internal/v1/product-sales")
    fun list(params: ProductSalesParams): ResponseEntity<ProductSalesResponse> {
        val query = params.toQuery()
        val result = listProductSalesService(query)
        val response = ProductSalesResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @Operation(summary = "판매 상위 상품(측정용)")
    @GetMapping("/internal/v1/product-sales/top")
    fun top(params: TopProductSalesParams): ResponseEntity<TopProductSalesResponse> {
        val query = params.toQuery()
        val result = listTopProductSalesService(query)
        val response = TopProductSalesResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }
}
