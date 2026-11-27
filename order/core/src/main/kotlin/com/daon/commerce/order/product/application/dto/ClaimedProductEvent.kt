package com.daon.commerce.order.product.application.dto

data class ClaimedProductEvent(
    val id: Long,
    val productId: Long,
    val version: Long,
    val payload: String,
    val attempts: Int,
)
