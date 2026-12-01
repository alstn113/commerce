package com.commerce.order.product.infra.kafka.dto

import com.commerce.order.product.domain.event.ProductEvent
import com.commerce.order.product.infra.persistence.entity.ProductEventType
import java.time.Instant

data class ProductEventMessage(
    val schemaVersion: Int = SCHEMA_VERSION,
    val type: ProductEventType,
    val eventId: String,
    val productId: Long,
    val version: Long,
    val occurredAt: Instant,
    val data: ProductSnapshotMessage,
) {
    companion object {
        const val SCHEMA_VERSION = 1

        fun of(eventId: String, event: ProductEvent, occurredAt: Instant): ProductEventMessage {
            return ProductEventMessage(
                type = ProductEventType.from(event),
                eventId = eventId,
                productId = event.snapshot.product.id,
                version = event.snapshot.product.version,
                occurredAt = occurredAt,
                data = ProductSnapshotMessage.from(event.snapshot),
            )
        }
    }
}
