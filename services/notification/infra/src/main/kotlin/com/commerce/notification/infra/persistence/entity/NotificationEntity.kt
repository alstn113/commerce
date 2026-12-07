package com.commerce.notification.infra.persistence.entity

import com.commerce.notification.application.dto.NotificationResult
import com.commerce.notification.application.dto.PendingNotification
import com.commerce.notification.domain.NotificationStatus
import com.commerce.notification.domain.OrderEvent
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "notifications")
class NotificationEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    var eventId: String,
    var createdAt: Instant,
    var userId: Long,
    var orderId: Long,
    var type: String,
    var message: String,
    @Enumerated(EnumType.STRING)
    var status: NotificationStatus,
    var attempts: Int = 0,
    var nextAttemptAt: Instant,
    var leaseToken: String? = null,
    var leaseUntil: Instant? = null,
    var sentAt: Instant? = null,
    var providerMessageId: String? = null,
    var lastError: String? = null,
    var occurredAt: Instant,
) {
    fun toPending(): PendingNotification {
        return PendingNotification(
            id = checkNotNull(id) { "notification not persisted" },
            eventId = eventId,
            userId = userId,
            message = message,
            attempts = attempts,
            occurredAt = minOf(occurredAt, createdAt),
        )
    }

    fun toResult(): NotificationResult {
        return NotificationResult(
            id = checkNotNull(id) { "notification not persisted" },
            orderId = orderId,
            type = type,
            message = message,
            status = status.name,
        )
    }

    companion object {
        fun of(event: OrderEvent, message: String, now: Instant): NotificationEntity {
            return NotificationEntity(
                eventId = event.eventId,
                createdAt = now,
                userId = event.userId,
                orderId = event.orderId,
                type = event.type,
                message = message,
                status = NotificationStatus.PENDING,
                nextAttemptAt = now,
                occurredAt = event.occurredAt,
            )
        }
    }
}
