package com.commerce.notification.infra.persistence.entity

import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "inbox")
class InboxEntity(
    @Id
    var eventId: String,
    var orderId: Long,
    var eventType: String,
    var occurredAt: Instant,
    var receivedAt: Instant,
)
