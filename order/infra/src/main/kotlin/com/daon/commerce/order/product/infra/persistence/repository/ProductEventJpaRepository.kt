package com.daon.commerce.order.product.infra.persistence.repository

import com.daon.commerce.order.product.infra.persistence.entity.ProductEventEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.NativeQuery
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface ProductEventJpaRepository : JpaRepository<ProductEventEntity, Long> {
    @NativeQuery(
        """
        SELECT claimed.* FROM product_events claimed
        WHERE claimed.status = 'SENDING' AND claimed.lease_until <= :now
          AND NOT EXISTS (
            SELECT 1 FROM product_events earlier
            WHERE earlier.product_id = claimed.product_id AND earlier.id < claimed.id AND earlier.status <> 'PUBLISHED'
          )
        ORDER BY claimed.id
        LIMIT :limit
        FOR UPDATE SKIP LOCKED
        """,
    )
    fun pickExpiredLeases(
        now: Instant,
        limit: Int,
    ): List<ProductEventEntity>

    @NativeQuery(
        """
        SELECT claimed.* FROM product_events claimed
        WHERE claimed.status = 'PENDING' AND claimed.next_attempt_at <= :now
          AND NOT EXISTS (
            SELECT 1 FROM product_events earlier
            WHERE earlier.product_id = claimed.product_id AND earlier.id < claimed.id AND earlier.status <> 'PUBLISHED'
          )
        ORDER BY claimed.id
        LIMIT :limit
        FOR UPDATE SKIP LOCKED
        """,
    )
    fun pickDue(
        now: Instant,
        limit: Int,
    ): List<ProductEventEntity>

    @Modifying
    @Query(
        """
        update ProductEventEntity productEvent
        set productEvent.status = com.daon.commerce.order.product.infra.persistence.entity.ProductEventStatus.SENDING,
            productEvent.leaseToken = :token,
            productEvent.leaseUntil = :until
        where productEvent.id in :ids
        """,
    )
    fun lease(
        ids: List<Long>,
        token: String,
        until: Instant,
    ): Int

    @Modifying
    @NativeQuery(
        """
        DELETE FROM product_events
        WHERE status = 'PUBLISHED' AND created_at < :before
        LIMIT 1000
        """,
    )
    fun purgePublished(before: Instant): Int
}
