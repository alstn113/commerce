package com.commerce.order.payment.infra.persistence.repository

import com.commerce.order.payment.domain.AttemptStatus
import com.commerce.order.payment.infra.persistence.entity.PaymentAttemptEntity
import jakarta.persistence.LockModeType
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface PaymentAttemptJpaRepository : JpaRepository<PaymentAttemptEntity, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select attempt from PaymentAttemptEntity attempt where attempt.id = :id")
    fun findForUpdate(id: String): PaymentAttemptEntity?

    fun findAllByOrderIdAndStatusNot(orderId: Long, status: AttemptStatus): List<PaymentAttemptEntity>

    fun findAllByOrderIdOrderByCreatedAt(orderId: Long): List<PaymentAttemptEntity>

    fun findAllByOrderIdAndStatusIn(orderId: Long, statuses: Collection<AttemptStatus>): List<PaymentAttemptEntity>

    @Query(
        """
        select a from PaymentAttemptEntity a
        where (a.status = com.commerce.order.payment.domain.AttemptStatus.PAYING and a.updatedAt <= :payingBefore)
           or (a.status = com.commerce.order.payment.domain.AttemptStatus.UNKNOWN and a.updatedAt <= :unknownBefore)
        order by a.updatedAt, a.id
        """,
    )
    fun findStuck(payingBefore: Instant, unknownBefore: Instant, limit: Limit): List<PaymentAttemptEntity>

    @Query(
        """
        select attempt.id from PaymentAttemptEntity attempt
        where attempt.approvedAt >= :from and attempt.approvedAt < :to
        """,
    )
    fun findApprovedBetween(from: Instant, to: Instant): List<String>

    @Modifying
    @Query(
        """
        update PaymentAttemptEntity attempt
        set attempt.status = com.commerce.order.payment.domain.AttemptStatus.PAYING,
            attempt.paymentKey = :paymentKey,
            attempt.updatedAt = :now
        where attempt.id = :id
        """,
    )
    fun startPaying(id: String, paymentKey: String, now: Instant): Int

    @Modifying
    @Query(
        """
        update PaymentAttemptEntity attempt
        set attempt.updatedAt = :now
        where attempt.id = :id
          and attempt.status = :status and attempt.updatedAt = :updatedAt
        """,
    )
    fun claim(
        id: String,
        status: AttemptStatus,
        updatedAt: Instant,
        now: Instant,
    ): Int
}
