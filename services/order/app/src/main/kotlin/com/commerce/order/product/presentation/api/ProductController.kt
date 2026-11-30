package com.commerce.order.product.presentation.api

import com.commerce.order.config.ApiOnly
import com.commerce.order.product.application.ChangeProductService
import com.commerce.order.product.application.CreateProductService
import com.commerce.order.product.application.DeleteProductService
import com.commerce.order.product.application.GetProductService
import com.commerce.order.product.application.ListProductsService
import com.commerce.order.product.application.dto.DeleteProductCommand
import com.commerce.order.product.application.dto.ProductQuery
import com.commerce.order.product.presentation.api.dto.ChangeProductRequest
import com.commerce.order.product.presentation.api.dto.CreateProductRequest
import com.commerce.order.product.presentation.api.dto.CreatedProductResponse
import com.commerce.order.product.presentation.api.dto.ListProductsParams
import com.commerce.order.product.presentation.api.dto.ProductAdminResponse
import com.commerce.order.product.presentation.api.dto.ProductDetailResponse
import com.commerce.order.product.presentation.api.dto.ProductListResponse
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class ProductController(
    private val createProductService: CreateProductService,
    private val changeProductService: ChangeProductService,
    private val deleteProductService: DeleteProductService,
    private val getProductService: GetProductService,
    private val listProductsService: ListProductsService,
) {
    @PostMapping("/api/v1/products")
    fun createProduct(@RequestBody @Valid request: CreateProductRequest): ResponseEntity<CreatedProductResponse> {
        val command = request.toCommand()
        val result = createProductService(command)
        val response = CreatedProductResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @PatchMapping("/api/v1/products/{productId}")
    fun changeProduct(
        @PathVariable productId: Long,
        @RequestBody @Valid request: ChangeProductRequest,
    ): ResponseEntity<ProductAdminResponse> {
        val command = request.toCommand(productId)
        val result = changeProductService(command)
        val response = ProductAdminResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @DeleteMapping("/api/v1/products/{productId}")
    fun deleteProduct(
        @PathVariable productId: Long,
        @RequestParam(required = false) expectedVersion: Long?,
    ): ResponseEntity<Void> {
        val command = DeleteProductCommand(
            productId = productId,
            expectedVersion = expectedVersion,
        )
        deleteProductService(command)
        return ResponseEntity
            .noContent()
            .build()
    }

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
