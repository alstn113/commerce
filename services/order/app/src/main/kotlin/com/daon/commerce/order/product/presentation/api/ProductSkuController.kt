package com.daon.commerce.order.product.presentation.api

import com.daon.commerce.order.config.ApiOnly
import com.daon.commerce.order.product.application.AddSkuService
import com.daon.commerce.order.product.application.ChangeSkuService
import com.daon.commerce.order.product.application.DeleteSkuService
import com.daon.commerce.order.product.application.dto.DeleteSkuCommand
import com.daon.commerce.order.product.presentation.api.dto.AddSkuRequest
import com.daon.commerce.order.product.presentation.api.dto.AddedSkuResponse
import com.daon.commerce.order.product.presentation.api.dto.ChangeSkuRequest
import com.daon.commerce.order.product.presentation.api.dto.ProductAdminResponse
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class ProductSkuController(
    private val addSkuService: AddSkuService,
    private val changeSkuService: ChangeSkuService,
    private val deleteSkuService: DeleteSkuService,
) {
    @PostMapping("/products/{productId}/skus")
    fun addSku(@PathVariable productId: Long, @RequestBody @Valid request: AddSkuRequest): AddedSkuResponse {
        val command = request.toCommand(productId)
        val result = addSkuService(command)
        return AddedSkuResponse.from(result)
    }

    @PatchMapping("/products/{productId}/skus/{skuId}")
    fun changeSku(
        @PathVariable productId: Long,
        @PathVariable skuId: Long,
        @RequestBody @Valid request: ChangeSkuRequest,
    ): ProductAdminResponse {
        val command = request.toCommand(
            productId = productId,
            skuId = skuId,
        )
        val result = changeSkuService(command)
        return ProductAdminResponse.from(result)
    }

    @DeleteMapping("/products/{productId}/skus/{skuId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteSku(
        @PathVariable productId: Long,
        @PathVariable skuId: Long,
        @RequestParam(required = false) expectedVersion: Long?,
    ) {
        val command = DeleteSkuCommand(
            productId = productId,
            skuId = skuId,
            expectedVersion = expectedVersion,
        )
        deleteSkuService(command)
    }
}
