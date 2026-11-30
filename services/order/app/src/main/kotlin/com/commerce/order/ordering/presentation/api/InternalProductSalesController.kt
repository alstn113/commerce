package com.commerce.order.ordering.presentation.api

import com.commerce.order.config.ApiOnly
import com.commerce.order.ordering.application.ListProductSalesService
import com.commerce.order.ordering.application.ListTopProductSalesService
import com.commerce.order.ordering.presentation.api.dto.ProductSalesParams
import com.commerce.order.ordering.presentation.api.dto.ProductSalesResponse
import com.commerce.order.ordering.presentation.api.dto.TopProductSalesParams
import com.commerce.order.ordering.presentation.api.dto.TopProductSalesResponse
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class InternalProductSalesController(
    private val listProductSalesService: ListProductSalesService,
    private val listTopProductSalesService: ListTopProductSalesService,
) {
    @GetMapping("/internal/v1/product-sales")
    fun list(params: ProductSalesParams): ResponseEntity<ProductSalesResponse> {
        val query = params.toQuery()
        val result = listProductSalesService(query)
        val response = ProductSalesResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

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
