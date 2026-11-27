package com.daon.commerce.order.outbox.infra.kafka.dto

import com.daon.commerce.order.outbox.domain.event.OrderEvent
import com.daon.commerce.order.outbox.infra.persistence.entity.OrderEventType
import java.time.Instant

data class OrderEventMessage(
    val eventId: String,
    val type: OrderEventType,
    val orderId: Long,
    val userId: Long,
    val occurredAt: Instant,
    val data: OrderEvent,
)
