package com.daon.commerce.notification.domain

import java.time.Instant

data class OrderEvent(
    val eventId: String,
    val type: String,
    val orderId: Long,
    val userId: Long,
    val occurredAt: Instant,
    val detail: OrderEventDetail?,
)
