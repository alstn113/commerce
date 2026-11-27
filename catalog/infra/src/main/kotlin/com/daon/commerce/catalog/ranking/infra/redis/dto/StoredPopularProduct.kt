package com.daon.commerce.catalog.ranking.infra.redis.dto

data class StoredPopularProduct(
    val productId: Long,
    val name: String,
    val price: Long,
)
