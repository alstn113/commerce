package commerce.notification.infra.persistence.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.time.Instant

@Entity
@Table(name = "inbox")
class InboxEntity(
    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "event_id", length = 36)
    var eventId: String,
    @Column(name = "order_id", nullable = false)
    var orderId: Long,
    @Column(nullable = false, length = 40)
    var type: String,
    @Column(name = "occurred_at", nullable = false)
    var occurredAt: Instant,
    @Column(name = "received_at", nullable = false)
    var receivedAt: Instant,
)
