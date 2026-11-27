package commerce.notification.infra.persistence.entity

import commerce.notification.application.dto.NotificationResult
import commerce.notification.application.dto.PendingNotification
import commerce.notification.domain.NotificationStatus
import commerce.notification.domain.OrderEvent
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.time.Instant

@Entity
@Table(name = "notifications")
class NotificationEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "event_id", nullable = false, length = 36)
    var eventId: String,
    @Column(name = "user_id", nullable = false)
    var userId: Long,
    @Column(name = "order_id", nullable = false)
    var orderId: Long,
    @Column(nullable = false, length = 40)
    var type: String,
    @Column(nullable = false, length = 500)
    var message: String,
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 10)
    var status: NotificationStatus,
    @Column(nullable = false)
    var attempts: Int = 0,
    @Column(name = "next_attempt_at", nullable = false)
    var nextAttemptAt: Instant,
    @Column(name = "lease_token", length = 36)
    var leaseToken: String? = null,
    @Column(name = "lease_until")
    var leaseUntil: Instant? = null,
    @Column(name = "sent_at")
    var sentAt: Instant? = null,
    @Column(name = "last_error", length = 200)
    var lastError: String? = null,
    @Column(name = "occurred_at")
    var occurredAt: Instant? = null,
) {
    fun toPending(): PendingNotification {
        return PendingNotification(
            id = checkNotNull(id) { "notification not persisted" },
            userId = userId,
            message = message,
            attempts = attempts,
            occurredAt = occurredAt,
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
        fun from(
            event: OrderEvent,
            message: String,
            now: Instant,
        ): NotificationEntity {
            return NotificationEntity(
                eventId = event.eventId,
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
