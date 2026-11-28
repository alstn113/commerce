package com.daon.commerce.display.viewing.domain

data class SnapshotItem(
    val productId: Long,
    val name: String,
    val price: Long,
    val soldOut: Boolean,
)
