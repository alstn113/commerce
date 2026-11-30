package com.commerce.order.product.presentation.api.dto

import com.commerce.order.product.application.dto.ChangeSkuCommand
import com.commerce.order.product.domain.Product
import com.commerce.order.product.domain.SkuStatus
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Positive

data class ChangeSkuRequest(
    @field:Positive
    val expectedVersion: Long? = null,
    @field:Positive
    @field:Max(Product.MAX_PRICE)
    val price: Long? = null,
    val status: SkuStatus? = null,
) {
    fun toCommand(productId: Long, skuId: Long): ChangeSkuCommand {
        return ChangeSkuCommand(
            productId = productId,
            skuId = skuId,
            expectedVersion = expectedVersion,
            price = price,
            status = status,
        )
    }
}
