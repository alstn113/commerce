package com.daon.commerce.display.viewing.infra.redis.dto

data class StoredItem(
    val productId: Long,
    val name: String,
    val price: Long,
    val soldOut: Boolean,
)
