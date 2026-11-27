package com.daon.commerce.order.product.infra.kafka.dto

import com.daon.commerce.order.product.domain.event.ProductEvent
import com.daon.commerce.order.product.infra.persistence.entity.ProductEventType
import java.time.Instant

data class ProductEventMessage(
    val type: ProductEventType,
    val eventId: String,
    val productId: Long,
    val version: Long,
    val occurredAt: Instant,
    val data: ProductSnapshotMessage,
) {
    companion object {
        fun of(
            eventId: String,
            event: ProductEvent,
            occurredAt: Instant,
        ): ProductEventMessage {
            return ProductEventMessage(
                type = ProductEventType.of(event),
                eventId = eventId,
                productId = event.product.id,
                version = event.product.version,
                occurredAt = occurredAt,
                data = ProductSnapshotMessage.from(event.product),
            )
        }
    }
}
