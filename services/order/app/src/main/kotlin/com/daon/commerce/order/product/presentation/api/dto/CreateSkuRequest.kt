package com.daon.commerce.order.product.presentation.api.dto

import com.daon.commerce.order.product.application.dto.NewSku
import com.daon.commerce.order.product.domain.Product
import com.daon.commerce.order.product.domain.Sku
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.PositiveOrZero
import jakarta.validation.constraints.Size

data class CreateSkuRequest(
    @field:Positive
    @field:Max(Product.MAX_PRICE)
    val price: Long,
    @field:PositiveOrZero
    @field:Max(Sku.MAX_STOCK.toLong())
    val stock: Int,
    @field:Size(max = Sku.MAX_OPTION_VALUE_LENGTH)
    val firstOptionValue: String? = null,
    @field:Size(max = Sku.MAX_OPTION_VALUE_LENGTH)
    val secondOptionValue: String? = null,
) {
    fun toNewSku(): NewSku {
        return NewSku(
            price = price,
            stock = stock,
            firstOptionValue = firstOptionValue.orEmpty(),
            secondOptionValue = secondOptionValue.orEmpty(),
        )
    }
}
