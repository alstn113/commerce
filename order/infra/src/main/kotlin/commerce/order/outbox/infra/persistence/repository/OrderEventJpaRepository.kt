package commerce.order.outbox.infra.persistence.repository

import commerce.order.outbox.infra.persistence.entity.OrderEventEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.NativeQuery
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface OrderEventJpaRepository : JpaRepository<OrderEventEntity, Long> {
    @NativeQuery(
        """
        SELECT claimed.* FROM order_events claimed
        WHERE claimed.status = 'SENDING' AND claimed.lease_until <= :now
          AND NOT EXISTS (
            SELECT 1 FROM order_events earlier
            WHERE earlier.order_id = claimed.order_id AND earlier.id < claimed.id AND earlier.status <> 'PUBLISHED'
          )
        ORDER BY claimed.id
        LIMIT :limit
        FOR UPDATE SKIP LOCKED
        """,
    )
    fun pickExpiredLeases(
        now: Instant,
        limit: Int,
    ): List<OrderEventEntity>

    @NativeQuery(
        """
        SELECT claimed.* FROM order_events claimed
        WHERE claimed.status = 'PENDING' AND claimed.next_attempt_at <= :now
          AND NOT EXISTS (
            SELECT 1 FROM order_events earlier
            WHERE earlier.order_id = claimed.order_id AND earlier.id < claimed.id AND earlier.status <> 'PUBLISHED'
          )
        ORDER BY claimed.id
        LIMIT :limit
        FOR UPDATE SKIP LOCKED
        """,
    )
    fun pickDue(
        now: Instant,
        limit: Int,
    ): List<OrderEventEntity>

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        """
        update OrderEventEntity orderEvent
        set orderEvent.status = 'SENDING', orderEvent.leaseToken = :token, orderEvent.leaseUntil = :until
        where orderEvent.id in :ids
        """,
    )
    fun lease(
        ids: List<Long>,
        token: String,
        until: Instant,
    ): Int

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @NativeQuery(
        """
        DELETE FROM order_events
        WHERE status = 'PUBLISHED' AND created_at < :before
        LIMIT 1000
        """,
    )
    fun purgePublished(before: Instant): Int
}
