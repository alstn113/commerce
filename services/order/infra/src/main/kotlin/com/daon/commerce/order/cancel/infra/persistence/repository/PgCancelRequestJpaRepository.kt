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
        INSERT INTO pg_cancel_requests(idempotency_key, attempt_id, payment_key, amount, reason, requested_at)
        VALUES (:key, :attemptId, :paymentKey, :amount, :reason, :requestedAt)
        ON DUPLICATE KEY UPDATE record_count = record_count + 1
        """,
    )
    fun insert(
        key: String,
        attemptId: String,
        paymentKey: String,
        amount: Long,
        reason: String,
        requestedAt: Instant,
    ): Int

    @Modifying
    @Query(
        """
        update PgCancelRequestEntity request
        set request.completedAt = coalesce(request.completedAt, :now)
        where request.idempotencyKey = :key
        """,
    )
    fun markDone(key: String, now: Instant): Int

    // 왜: 기록한 호출이 하나뿐이고 끝나지 않은 행만 지웁니다. 둘 이상이 기록했으면 PG에 보냈는지 알 수 없어 14일 가드를 남깁니다.
    @Modifying
    @NativeQuery(
        """
        DELETE FROM pg_cancel_requests
        WHERE idempotency_key IN (:keys) AND completed_at IS NULL AND record_count = 1
        """,
    )
    fun deleteUnsent(keys: Collection<String>): Int
}
