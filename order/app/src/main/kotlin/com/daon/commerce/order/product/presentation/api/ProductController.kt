package com.daon.commerce.order.product.presentation.api

import com.daon.commerce.order.config.ApiOnly
import com.daon.commerce.order.product.application.ChangeProductService
import com.daon.commerce.order.product.application.CreateProductService
import com.daon.commerce.order.product.application.DeleteProductService
import com.daon.commerce.order.product.application.GetProductService
import com.daon.commerce.order.product.application.ListProductsService
import com.daon.commerce.order.product.application.dto.DeleteProductCommand
import com.daon.commerce.order.product.application.dto.ProductQuery
import com.daon.commerce.order.product.presentation.api.dto.ChangeProductRequest
import com.daon.commerce.order.product.presentation.api.dto.CreateProductRequest
import com.daon.commerce.order.product.presentation.api.dto.CreatedProductResponse
import com.daon.commerce.order.product.presentation.api.dto.ListProductsParams
import com.daon.commerce.order.product.presentation.api.dto.ProductAdminResponse
import com.daon.commerce.order.product.presentation.api.dto.ProductDetailResponse
import com.daon.commerce.order.product.presentation.api.dto.ProductListResponse
import com.daon.commerce.order.product.presentation.api.dto.ProductResponse
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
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
    @PostMapping("/products")
    fun createProduct(@RequestBody @Valid request: CreateProductRequest): CreatedProductResponse {
        val command = request.toCommand()
        val result = createProductService(command)
        return CreatedProductResponse.from(result)
    }

    @PatchMapping("/products/{productId}")
    fun changeProduct(
        @PathVariable productId: Long,
        @RequestBody @Valid request: ChangeProductRequest,
    ): ProductAdminResponse {
        val command = request.toCommand(productId)
        val result = changeProductService(command)
        return ProductAdminResponse.from(result)
    }

    @DeleteMapping("/products/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteProduct(@PathVariable productId: Long, @RequestParam(required = false) expectedVersion: Long?) {
        val command = DeleteProductCommand(
            productId = productId,
            expectedVersion = expectedVersion,
        )
        deleteProductService(command)
    }

    @GetMapping("/products/{productId}")
    fun getProduct(@PathVariable productId: Long): ProductDetailResponse {
        val query = ProductQuery(productId)
        val result = getProductService(query)
        return ProductDetailResponse.from(result)
    }

    @GetMapping("/products")
    fun listProducts(@Valid params: ListProductsParams): ProductListResponse {
        val query = params.toQuery()
        val result = listProductsService(query)
        return ProductListResponse.from(result)
    }
}
