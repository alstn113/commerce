package com.daon.commerce.order.product.infra.persistence.entity

import com.daon.commerce.order.product.application.dto.ClaimedProductEvent
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "product_events")
class ProductEventEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    @Column(columnDefinition = "CHAR(36)")
    var eventId: String,
    var productId: Long,
    var version: Long,
    @Enumerated(EnumType.STRING)
    var type: ProductEventType,
    @Column(columnDefinition = "TEXT")
    var payload: String,
    @Enumerated(EnumType.STRING)
    var status: ProductEventStatus,
    var attempts: Int = 0,
    var nextAttemptAt: Instant,
    var leaseToken: String? = null,
    var leaseUntil: Instant? = null,
    var createdAt: Instant,
) {
    fun toClaimed(): ClaimedProductEvent {
        return ClaimedProductEvent(
            id = checkNotNull(id) { "product event not persisted" },
            productId = productId,
            version = version,
            payload = payload,
            attempts = attempts,
        )
    }
}
