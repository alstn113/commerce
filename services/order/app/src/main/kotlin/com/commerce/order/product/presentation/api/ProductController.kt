package com.commerce.order.product.presentation.api

import com.commerce.order.config.ApiOnly
import com.commerce.order.product.application.GetProductService
import com.commerce.order.product.application.ListProductsService
import com.commerce.order.product.application.dto.ProductQuery
import com.commerce.order.product.presentation.api.dto.ListProductsParams
import com.commerce.order.product.presentation.api.dto.ProductDetailResponse
import com.commerce.order.product.presentation.api.dto.ProductListResponse
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class ProductController(
    private val getProductService: GetProductService,
    private val listProductsService: ListProductsService,
) {
    @GetMapping("/api/v1/products/{productId}")
    fun getProduct(@PathVariable productId: Long): ResponseEntity<ProductDetailResponse> {
        val query = ProductQuery(productId)
        val result = getProductService(query)
        val response = ProductDetailResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @GetMapping("/api/v1/products")
    fun listProducts(@Valid params: ListProductsParams): ResponseEntity<ProductListResponse> {
        val query = params.toQuery()
        val result = listProductsService(query)
        val response = ProductListResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }
}
