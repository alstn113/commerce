package com.daon.commerce.order.cancel.infra.persistence.repository

import com.daon.commerce.order.cancel.infra.persistence.entity.PgCancelRequestEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.NativeQuery
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface PgCancelRequestJpaRepository : JpaRepository<PgCancelRequestEntity, String> {
    @Modifying
    @NativeQuery(
        """
        INSERT INTO pg_cancel_requests(idempotency_key, attempt_id, payment_key, amount, reason, first_sent_at)
        VALUES (:key, :attemptId, :paymentKey, :amount, :reason, :firstSentAt)
        ON DUPLICATE KEY UPDATE idempotency_key = idempotency_key
        """,
    )
    fun insert(
        key: String,
        attemptId: String,
        paymentKey: String,
        amount: Long,
        reason: String,
        firstSentAt: Instant,
    ): Int

    @Modifying
    @Query(
        """
        update PgCancelRequestEntity request
        set request.completedAt = coalesce(request.completedAt, :now)
        where request.idempotencyKey = :key
        """,
    )
    fun markDone(
        key: String,
        now: Instant,
    ): Int
}
