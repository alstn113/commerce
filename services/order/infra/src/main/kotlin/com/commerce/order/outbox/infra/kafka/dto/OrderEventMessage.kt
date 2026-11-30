package com.commerce.order.outbox.infra.kafka.dto

import com.commerce.order.outbox.domain.event.OrderEvent
import com.commerce.order.outbox.infra.persistence.entity.OrderEventType
import java.time.Instant

data class OrderEventMessage(
    val schemaVersion: Int = SCHEMA_VERSION,
    val eventId: String,
    val type: OrderEventType,
    val orderId: Long,
    val userId: Long,
    val occurredAt: Instant,
    val data: OrderEvent,
) {
    companion object {
        const val SCHEMA_VERSION = 1
    }
}
