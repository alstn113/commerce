package com.daon.commerce.order.product.presentation.api

import com.daon.commerce.order.config.ApiOnly
import com.daon.commerce.order.product.application.CreateProductService
import com.daon.commerce.order.product.presentation.api.dto.CreateProductRequest
import com.daon.commerce.order.product.presentation.api.dto.CreatedProductResponse
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class ProductController(private val createProductService: CreateProductService) {
    @PostMapping("/products")
    fun createProduct(@RequestBody request: CreateProductRequest): CreatedProductResponse {
        return CreatedProductResponse(createProductService(request.toCommand()))
    }
}
