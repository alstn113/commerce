package com.commerce.order.product.presentation.api

import com.commerce.order.config.ApiOnly
import com.commerce.order.config.OpenApiConfig
import com.commerce.order.config.SecurityConfig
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
import com.commerce.order.product.presentation.api.dto.ProductResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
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
    @Operation(summary = "상품 등록")
    @SecurityRequirement(name = OpenApiConfig.USER_JWT, scopes = [SecurityConfig.ADMIN_ROLE])
    @PostMapping("/api/v1/products")
    fun createProduct(@RequestBody @Valid request: CreateProductRequest): CreatedProductResponse {
        val command = request.toCommand()
        val result = createProductService(command)
        return CreatedProductResponse.from(result)
    }

    @Operation(summary = "상품 수정")
    @SecurityRequirement(name = OpenApiConfig.USER_JWT, scopes = [SecurityConfig.ADMIN_ROLE])
    @PatchMapping("/api/v1/products/{productId}")
    fun changeProduct(
        @PathVariable productId: Long,
        @RequestBody @Valid request: ChangeProductRequest,
    ): ProductAdminResponse {
        val command = request.toCommand(productId)
        val result = changeProductService(command)
        return ProductAdminResponse.from(result)
    }

    @Operation(summary = "상품 삭제")
    @SecurityRequirement(name = OpenApiConfig.USER_JWT, scopes = [SecurityConfig.ADMIN_ROLE])
    @DeleteMapping("/api/v1/products/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteProduct(@PathVariable productId: Long, @RequestParam(required = false) expectedVersion: Long?) {
        val command = DeleteProductCommand(
            productId = productId,
            expectedVersion = expectedVersion,
        )
        deleteProductService(command)
    }

    @Operation(summary = "상품 상세 조회")
    @GetMapping("/api/v1/products/{productId}")
    fun getProduct(@PathVariable productId: Long): ProductDetailResponse {
        val query = ProductQuery(productId)
        val result = getProductService(query)
        return ProductDetailResponse.from(result)
    }

    @Operation(summary = "상품 목록")
    @GetMapping("/api/v1/products")
    fun listProducts(@Valid params: ListProductsParams): ProductListResponse {
        val query = params.toQuery()
        val result = listProductsService(query)
        return ProductListResponse.from(result)
    }
}
