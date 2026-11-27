package commerce.order.payment.infra.persistence.repository

import commerce.order.payment.infra.persistence.entity.PaymentAttemptEntity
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

    fun findAllByOrderIdAndStatusNot(
        orderId: Long,
        status: String,
    ): List<PaymentAttemptEntity>

    fun findAllByOrderIdOrderByCreatedAt(orderId: Long): List<PaymentAttemptEntity>

    fun findAllByOrderIdAndStatusIn(
        orderId: Long,
        statuses: Collection<String>,
    ): List<PaymentAttemptEntity>

    @Query("select attempt.paymentKey from PaymentAttemptEntity attempt where attempt.id = :id")
    fun findPaymentKey(id: String): String?

    fun findAllByStatusInAndUpdatedAtLessThanEqualOrderByUpdatedAt(
        statuses: Collection<String>,
        updatedBefore: Instant,
        limit: Limit,
    ): List<PaymentAttemptEntity>

    @Query(
        """
        select attempt.id from PaymentAttemptEntity attempt
        where attempt.approvedAt >= :from and attempt.approvedAt < :to
        """,
    )
    fun findApprovedBetween(
        from: Instant,
        to: Instant,
    ): List<String>

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        """
        update PaymentAttemptEntity attempt
        set attempt.status = 'PAYING', attempt.paymentKey = :paymentKey, attempt.updatedAt = :now
        where attempt.id = :id
        """,
    )
    fun startPaying(
        id: String,
        paymentKey: String,
        now: Instant,
    ): Int

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        """
        update PaymentAttemptEntity attempt
        set attempt.updatedAt = :now
        where attempt.id = :id and attempt.status in ('PAYING', 'UNKNOWN')
        """,
    )
    fun touch(
        id: String,
        now: Instant,
    ): Int
}
