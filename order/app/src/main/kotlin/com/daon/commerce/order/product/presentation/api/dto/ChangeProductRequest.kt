package com.daon.commerce.order.product.presentation.api.dto

import com.daon.commerce.order.product.application.dto.ChangeProductCommand
import com.daon.commerce.order.product.domain.Product
import com.daon.commerce.order.product.domain.ProductStatus
import com.fasterxml.jackson.annotation.JsonSetter
import com.fasterxml.jackson.annotation.Nulls
import jakarta.validation.constraints.Null
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.Size

data class ChangeProductRequest(
    @field:Positive
    val expectedVersion: Long?,
    @field:Pattern(regexp = NOT_BLANK)
    @field:Pattern(regexp = Product.NAME_WITHOUT_CONTROL_CHARACTERS)
    @field:Size(max = Product.MAX_NAME_LENGTH)
    val name: String?,
    @field:Pattern(regexp = NOT_BLANK)
    @field:Size(max = Product.MAX_CATEGORY_LENGTH)
    val category: String?,
    @field:Size(max = Product.MAX_OPTION_AXES)
    val optionNames: List<String>?,
    val status: ProductStatus?,
    @field:Null
    @param:JsonSetter(nulls = Nulls.FAIL)
    val price: Long? = null,
) {
    fun toCommand(productId: Long): ChangeProductCommand {
        return ChangeProductCommand(
            productId = productId,
            expectedVersion = expectedVersion,
            name = name,
            category = category,
            optionNames = optionNames,
            status = status,
        )
    }

    companion object {
        private const val NOT_BLANK = "(?s).*\\S.*"
    }
}
