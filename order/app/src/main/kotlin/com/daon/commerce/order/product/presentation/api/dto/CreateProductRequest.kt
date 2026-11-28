package com.daon.commerce.order.product.presentation.api.dto

import com.daon.commerce.order.product.application.dto.CreateProductCommand
import com.daon.commerce.order.product.application.dto.NewSku
import com.daon.commerce.order.product.domain.Product
import com.daon.commerce.order.product.domain.Sku
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.PositiveOrZero
import jakarta.validation.constraints.Size

data class CreateProductRequest(
    @field:NotBlank
    @field:Size(max = Product.MAX_NAME_LENGTH)
    val name: String,
    @field:Positive
    @field:Max(Product.MAX_PRICE)
    val price: Long,
    @field:PositiveOrZero
    @field:Max(Sku.MAX_STOCK.toLong())
    val stock: Int,
    @field:NotBlank
    @field:Size(max = Product.MAX_CATEGORY_LENGTH)
    val category: String = Product.DEFAULT_CATEGORY,
) {
    fun toCommand(): CreateProductCommand {
        return CreateProductCommand(
            name = name,
            category = category,
            skus = listOf(NewSku(price = price, stock = stock)),
        )
    }
}
