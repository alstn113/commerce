package com.commerce.order.outbox.infra.persistence.repository

import com.commerce.order.outbox.infra.persistence.entity.CouponUsageCommandEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.NativeQuery
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface CouponUsageCommandJpaRepository : JpaRepository<CouponUsageCommandEntity, Long> {
    @NativeQuery(
        """
        SELECT id FROM coupon_usage_commands
        WHERE status = 'SENDING' AND lease_until <= :now
        ORDER BY id
        LIMIT :limit
        FOR UPDATE SKIP LOCKED
        """,
    )
    fun pickExpiredLeases(now: Instant, limit: Int): List<Long>

    @NativeQuery(
        """
        SELECT id FROM coupon_usage_commands
        WHERE status = 'PENDING' AND next_attempt_at <= :now
        ORDER BY id
        LIMIT :limit
        FOR UPDATE SKIP LOCKED
        """,
    )
    fun pickDue(now: Instant, limit: Int): List<Long>

    @Modifying
    @Query(
        """
        update CouponUsageCommandEntity entry
        set entry.status = com.commerce.order.outbox.infra.persistence.entity.CouponCommandStatus.SENDING,
            entry.leaseToken = :token,
            entry.leaseUntil = :until
        where entry.id in :ids
        """,
    )
    fun lease(ids: List<Long>, token: String, until: Instant): Int

    @Modifying
    @NativeQuery(
        """
        DELETE FROM coupon_usage_commands
        WHERE status IN ('DONE', 'FAILED') AND created_at < :before
        LIMIT :limit
        """,
    )
    fun purgeClosed(before: Instant, limit: Int): Int
}
