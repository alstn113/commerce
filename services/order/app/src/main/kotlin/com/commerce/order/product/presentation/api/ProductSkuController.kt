package com.commerce.order.product.presentation.api

import com.commerce.order.config.ApiOnly
import com.commerce.order.product.application.AddSkuService
import com.commerce.order.product.application.ChangeSkuService
import com.commerce.order.product.application.DeleteSkuService
import com.commerce.order.product.application.GetProductAdminService
import com.commerce.order.product.application.dto.DeleteSkuCommand
import com.commerce.order.product.application.dto.ProductQuery
import com.commerce.order.product.presentation.api.dto.AddSkuRequest
import com.commerce.order.product.presentation.api.dto.AddedSkuResponse
import com.commerce.order.product.presentation.api.dto.ChangeSkuRequest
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
class ProductSkuController(
    private val addSkuService: AddSkuService,
    private val changeSkuService: ChangeSkuService,
    private val deleteSkuService: DeleteSkuService,
    private val getProductAdminService: GetProductAdminService,
) {
    @GetMapping("/api/v1/products/{productId}/skus")
    fun skus(@PathVariable productId: Long): ResponseEntity<ProductAdminResponse> {
        val query = ProductQuery(productId)
        val result = getProductAdminService(query)
        val response = ProductAdminResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @PostMapping("/api/v1/products/{productId}/skus")
    fun addSku(
        @PathVariable productId: Long,
        @Valid @RequestBody request: AddSkuRequest,
    ): ResponseEntity<AddedSkuResponse> {
        val command = request.toCommand(productId)
        val result = addSkuService(command)
        val response = AddedSkuResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @PatchMapping("/api/v1/products/{productId}/skus/{skuId}")
    fun changeSku(
        @PathVariable productId: Long,
        @PathVariable skuId: Long,
        @Valid @RequestBody request: ChangeSkuRequest,
    ): ResponseEntity<ProductAdminResponse> {
        val command = request.toCommand(
            productId = productId,
            skuId = skuId,
        )
        val result = changeSkuService(command)
        val response = ProductAdminResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @DeleteMapping("/api/v1/products/{productId}/skus/{skuId}")
    fun deleteSku(
        @PathVariable productId: Long,
        @PathVariable skuId: Long,
        @RequestParam(required = false) expectedVersion: Long?,
    ): ResponseEntity<Void> {
        val command = DeleteSkuCommand(
            productId = productId,
            skuId = skuId,
            expectedVersion = expectedVersion,
        )
        deleteSkuService(command)
        return ResponseEntity
            .noContent()
            .build()
    }
}
