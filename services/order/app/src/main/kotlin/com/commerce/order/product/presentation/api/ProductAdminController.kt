package com.commerce.order.product.presentation.api

import com.commerce.order.config.ApiOnly
import com.commerce.order.product.application.ChangeProductService
import com.commerce.order.product.application.CreateProductService
import com.commerce.order.product.application.DeleteProductService
import com.commerce.order.product.application.ListAdminProductsService
import com.commerce.order.product.application.dto.DeleteProductCommand
import com.commerce.order.product.presentation.api.dto.AdminProductPageResponse
import com.commerce.order.product.presentation.api.dto.ChangeProductRequest
import com.commerce.order.product.presentation.api.dto.CreateProductRequest
import com.commerce.order.product.presentation.api.dto.CreatedProductResponse
import com.commerce.order.product.presentation.api.dto.ListAdminProductsParams
import com.commerce.order.product.presentation.api.dto.ProductAdminResponse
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
class ProductAdminController(
    private val createProductService: CreateProductService,
    private val changeProductService: ChangeProductService,
    private val deleteProductService: DeleteProductService,
    private val listAdminProductsService: ListAdminProductsService,
) {
    @GetMapping("/api/v1/admin/products")
    fun listAdminProducts(@Valid params: ListAdminProductsParams): ResponseEntity<AdminProductPageResponse> {
        val query = params.toQuery()
        val result = listAdminProductsService(query)
        val response = AdminProductPageResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @PostMapping("/api/v1/products")
    fun createProduct(@Valid @RequestBody request: CreateProductRequest): ResponseEntity<CreatedProductResponse> {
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
        @Valid @RequestBody request: ChangeProductRequest,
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
}
