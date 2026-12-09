package com.commerce.order.outbox.infra.persistence.repository

import com.commerce.order.outbox.infra.persistence.entity.OrderOutboxEventEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.NativeQuery
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface OrderOutboxEventJpaRepository : JpaRepository<OrderOutboxEventEntity, Long> {
    @NativeQuery(
        """
        SELECT claimed.* FROM order_outbox_events claimed
        WHERE claimed.status = 'SENDING' AND claimed.lease_until <= :now
          AND NOT EXISTS (
            SELECT 1 FROM order_outbox_events earlier
            WHERE earlier.order_id = claimed.order_id AND earlier.id < claimed.id AND earlier.status <> 'PUBLISHED'
          )
        ORDER BY claimed.id
        LIMIT :limit
        FOR UPDATE SKIP LOCKED
        """,
    )
    fun pickExpiredLeases(now: Instant, limit: Int): List<OrderOutboxEventEntity>

    @NativeQuery(
        """
        SELECT claimed.* FROM order_outbox_events claimed
        WHERE claimed.status = 'PENDING' AND claimed.next_attempt_at <= :now
          AND NOT EXISTS (
            SELECT 1 FROM order_outbox_events earlier
            WHERE earlier.order_id = claimed.order_id AND earlier.id < claimed.id AND earlier.status <> 'PUBLISHED'
          )
        ORDER BY claimed.id
        LIMIT :limit
        FOR UPDATE SKIP LOCKED
        """,
    )
    fun pickDue(now: Instant, limit: Int): List<OrderOutboxEventEntity>

    @Modifying
    @Query(
        """
        update OrderOutboxEventEntity orderEvent
        set orderEvent.status = com.commerce.order.outbox.infra.persistence.entity.OrderEventStatus.SENDING,
            orderEvent.leaseToken = :token,
            orderEvent.leaseUntil = :until
        where orderEvent.id in :ids
        """,
    )
    fun lease(ids: List<Long>, token: String, until: Instant): Int

    @Modifying
    @NativeQuery(
        """
        DELETE FROM order_outbox_events
        WHERE status = 'PUBLISHED' AND created_at < :before
        LIMIT :limit
        """,
    )
    fun purgePublished(before: Instant, limit: Int): Int
}
