package com.commerce.order.outbox.domain.event

data class OrderEventItem(val productId: Long, val quantity: Int)
