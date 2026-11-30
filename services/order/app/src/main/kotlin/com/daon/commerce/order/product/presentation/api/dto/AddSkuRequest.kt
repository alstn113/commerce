package com.daon.commerce.order.product.presentation.api.dto

import com.daon.commerce.order.product.application.dto.AddSkuCommand
import com.daon.commerce.order.product.domain.Product
import com.daon.commerce.order.product.domain.Sku
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.PositiveOrZero
import jakarta.validation.constraints.Size

data class AddSkuRequest(
    @field:Positive
    @field:Max(Product.MAX_PRICE)
    val price: Long,
    @field:PositiveOrZero
    @field:Max(Sku.MAX_STOCK.toLong())
    val stock: Int,
    @field:Positive
    val expectedVersion: Long? = null,
    @field:Size(max = Sku.MAX_OPTION_VALUE_LENGTH)
    val firstOptionValue: String? = null,
    @field:Size(max = Sku.MAX_OPTION_VALUE_LENGTH)
    val secondOptionValue: String? = null,
) {
    fun toCommand(productId: Long): AddSkuCommand {
        return AddSkuCommand(
            productId = productId,
            price = price,
            stock = stock,
            expectedVersion = expectedVersion,
            firstOptionValue = firstOptionValue,
            secondOptionValue = secondOptionValue,
        )
    }
}
