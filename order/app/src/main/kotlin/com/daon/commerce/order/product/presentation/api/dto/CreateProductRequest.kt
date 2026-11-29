package com.daon.commerce.order.product.presentation.api.dto

import com.daon.commerce.order.product.application.dto.CreateProductCommand
import com.daon.commerce.order.product.application.dto.NewSku
import com.daon.commerce.order.product.domain.Product
import com.daon.commerce.order.product.domain.Sku
import com.fasterxml.jackson.annotation.JsonSetter
import com.fasterxml.jackson.annotation.Nulls
import jakarta.validation.Valid
import jakarta.validation.constraints.AssertTrue
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.PositiveOrZero
import jakarta.validation.constraints.Size

data class CreateProductRequest(
    @field:NotBlank
    @field:Size(max = Product.MAX_NAME_LENGTH)
    @field:Pattern(regexp = Product.NAME_WITHOUT_CONTROL_CHARACTERS)
    val name: String,
    @field:Positive
    @field:Max(Product.MAX_PRICE)
    val price: Long? = null,
    @field:PositiveOrZero
    @field:Max(Sku.MAX_STOCK.toLong())
    val stock: Int? = null,
    @field:NotBlank
    @field:Size(max = Product.MAX_CATEGORY_LENGTH)
    val category: String = Product.DEFAULT_CATEGORY,
    @field:Size(max = Product.MAX_OPTION_AXES)
    val optionNames: List<String>? = null,
    @field:Valid
    @field:Size(min = 1, max = Sku.MAX_ALIVE)
    @param:JsonSetter(nulls = Nulls.FAIL)
    val skus: List<CreateSkuRequest>? = null,
) {
    @get:AssertTrue
    val isOneSkuInputOnly: Boolean
        get() {
            val defaultSkuForm = price != null && stock != null && skus == null && optionNames == null
            val skuListForm = price == null && stock == null && skus != null
            return defaultSkuForm || skuListForm
        }

    fun toCommand(): CreateProductCommand {
        val requestedSkus = skus
        return CreateProductCommand(
            name = name,
            category = category,
            optionNames = optionNames.orEmpty(),
            skus = if (requestedSkus == null) {
                listOf(NewSku(price = checkNotNull(price), stock = checkNotNull(stock)))
            } else {
                requestedSkus.map { sku -> sku.toNewSku() }
            },
        )
    }
}
