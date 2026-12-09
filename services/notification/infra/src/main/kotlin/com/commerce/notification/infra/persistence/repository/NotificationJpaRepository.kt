package com.commerce.notification.infra.persistence.repository

import com.commerce.notification.infra.persistence.entity.NotificationEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface NotificationJpaRepository : JpaRepository<NotificationEntity, Long> {
    fun findByUserIdOrderById(userId: Long): List<NotificationEntity>

    @Modifying
    @Query(
        nativeQuery = true,
        value = """
            INSERT INTO notifications (
                event_id, user_id, order_id, event_type, message, occurred_at, created_at, status, next_attempt_at
            ) VALUES (:eventId, :userId, :orderId, :eventType, :message, :occurredAt, :now, 'PENDING', :now)
            ON DUPLICATE KEY UPDATE event_id = notifications.event_id
        """,
    )
    fun insertIfAbsent(
        eventId: String,
        userId: Long,
        orderId: Long,
        eventType: String,
        message: String,
        occurredAt: Instant,
        now: Instant,
    )

    @Query(
        nativeQuery = true,
        value = """
            SELECT * FROM notifications
            WHERE status IN ('CLAIMED', 'SENDING') AND lease_until <= :now
            ORDER BY id
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
        """,
    )
    fun lockExpiredLeases(now: Instant, limit: Int): List<NotificationEntity>

    @Query(
        nativeQuery = true,
        value = """
            SELECT * FROM notifications
            WHERE status = 'PENDING' AND next_attempt_at <= :now
            ORDER BY id
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
        """,
    )
    fun lockDuePending(now: Instant, limit: Int): List<NotificationEntity>

    @Modifying
    @Query(
        nativeQuery = true,
        value = """
            DELETE FROM notifications
            WHERE status IN ('ACCEPTED', 'DEAD') AND next_attempt_at < :before
            LIMIT :limit
        """,
    )
    fun purgeFinished(before: Instant, limit: Int): Int
}
