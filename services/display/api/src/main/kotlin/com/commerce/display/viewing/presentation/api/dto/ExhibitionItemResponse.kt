package com.commerce.display.viewing.presentation.api.dto

import com.commerce.display.viewing.application.dto.ExhibitionItemResult

data class ExhibitionItemResponse(
    val productId: Long,
    val name: String,
    val price: Long,
    val soldOut: Boolean?,
) {
    companion object {
        fun from(result: ExhibitionItemResult): ExhibitionItemResponse {
            return ExhibitionItemResponse(
                productId = result.productId,
                name = result.name,
                price = result.price,
                soldOut = result.soldOut,
            )
        }
    }
}
