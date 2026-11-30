package com.commerce.display.viewing.application.dto

data class ExhibitionItemResult(
    val productId: Long,
    val name: String,
    val price: Long,
    val soldOut: Boolean?,
)
