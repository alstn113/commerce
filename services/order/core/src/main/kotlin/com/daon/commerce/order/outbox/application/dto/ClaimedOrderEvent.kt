package com.daon.commerce.order.outbox.application.dto

data class ClaimedOrderEvent(
    val id: Long,
    val orderId: Long,
    val payload: String,
    val attempts: Int,
)
