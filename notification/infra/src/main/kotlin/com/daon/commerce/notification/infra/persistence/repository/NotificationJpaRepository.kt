package com.daon.commerce.notification.infra.persistence.repository

import com.daon.commerce.notification.infra.persistence.entity.NotificationEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface NotificationJpaRepository : JpaRepository<NotificationEntity, Long> {
    fun findByUserIdOrderById(userId: Long): List<NotificationEntity>

    @Query(
        nativeQuery = true,
        value = """
            SELECT * FROM notifications
            WHERE status = 'SENDING' AND lease_until <= :now
            ORDER BY id
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
        """,
    )
    fun lockExpiredLeases(
        now: Instant,
        limit: Int,
    ): List<NotificationEntity>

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
    fun lockDuePending(
        now: Instant,
        limit: Int,
    ): List<NotificationEntity>

    @Modifying
    @Query(
        nativeQuery = true,
        value = """
            DELETE FROM notifications
            WHERE status IN ('SENT', 'DEAD') AND next_attempt_at < :before
            LIMIT :limit
        """,
    )
    fun purgeFinished(
        before: Instant,
        limit: Int,
    ): Int
}
