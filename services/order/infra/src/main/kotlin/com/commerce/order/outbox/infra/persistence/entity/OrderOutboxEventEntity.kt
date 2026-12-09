package com.commerce.order.outbox.infra.persistence.entity

import com.commerce.order.outbox.application.dto.ClaimedOrderEvent
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "order_outbox_events")
class OrderOutboxEventEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    var eventId: String,
    var orderId: Long,
    var userId: Long,
    @Enumerated(EnumType.STRING)
    var type: OrderEventType,
    var payload: String,
    @Enumerated(EnumType.STRING)
    var status: OrderEventStatus,
    var attempts: Int = 0,
    var nextAttemptAt: Instant,
    var leaseToken: String? = null,
    var leaseUntil: Instant? = null,
    var createdAt: Instant,
) {
    fun toClaimed(): ClaimedOrderEvent {
        return ClaimedOrderEvent(
            id = checkNotNull(id) { "order event not persisted" },
            orderId = orderId,
            payload = payload,
            attempts = attempts,
        )
    }
}
