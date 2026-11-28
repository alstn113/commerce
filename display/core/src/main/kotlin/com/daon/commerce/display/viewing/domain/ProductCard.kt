package com.daon.commerce.display.viewing.domain

data class ProductCard(
    val productId: Long,
    val name: String,
    val price: Long,
    val onSale: Boolean,
    val purchasable: Boolean,
)
