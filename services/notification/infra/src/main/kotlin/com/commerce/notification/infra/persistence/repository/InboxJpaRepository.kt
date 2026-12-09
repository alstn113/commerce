package com.commerce.notification.infra.persistence.repository

import com.commerce.notification.infra.persistence.entity.InboxEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface InboxJpaRepository : JpaRepository<InboxEntity, String> {
    @Modifying
    @Query(
        nativeQuery = true,
        value = """
            INSERT IGNORE INTO inbox(event_id, order_id, event_type, occurred_at, received_at)
            VALUES (:eventId, :orderId, :eventType, :occurredAt, :receivedAt)
        """,
    )
    fun insertIgnore(
        eventId: String,
        orderId: Long,
        eventType: String,
        occurredAt: Instant,
        receivedAt: Instant,
    ): Int

    @Modifying
    @Query(
        nativeQuery = true,
        value = """
            DELETE FROM inbox
            WHERE received_at < :before
            LIMIT :limit
        """,
    )
    fun purge(before: Instant, limit: Int): Int
}
