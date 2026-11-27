package com.daon.commerce.order.payment.infra.persistence

import com.daon.commerce.order.payment.application.dto.StuckAttempt
import com.daon.commerce.order.payment.application.port.PaymentAttemptRepository
import com.daon.commerce.order.payment.domain.AttemptStatus
import com.daon.commerce.order.payment.domain.InternalPayment
import com.daon.commerce.order.payment.domain.PaymentAttempt
import com.daon.commerce.order.payment.infra.persistence.entity.PaymentAttemptEntity
import com.daon.commerce.order.payment.infra.persistence.repository.PaymentAttemptJpaRepository
import com.daon.commerce.order.payment.infra.persistence.repository.PaymentAttemptQueryRepository
import jakarta.persistence.EntityManager
import org.springframework.data.domain.Limit
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Repository
@Transactional
class PaymentAttemptPersistenceAdapter(
    private val paymentAttemptJpaRepository: PaymentAttemptJpaRepository,
    private val paymentAttemptQueryRepository: PaymentAttemptQueryRepository,
    private val entityManager: EntityManager,
) : PaymentAttemptRepository {
    override fun create(
        id: String,
        orderId: Long,
        userCouponId: Long?,
        usageId: String?,
        now: Instant,
    ) {
        entityManager.persist(
            PaymentAttemptEntity(
                id = id,
                orderId = orderId,
                status = AttemptStatus.RESERVING,
                userCouponId = userCouponId,
                usageId = usageId,
                createdAt = now,
                updatedAt = now,
            ),
        )
        entityManager.flush()
    }

    override fun openAttempts(orderId: Long): List<PaymentAttempt> {
        return paymentAttemptJpaRepository
            .findAllByOrderIdAndStatusNot(
                orderId = orderId,
                status = AttemptStatus.CLOSED,
            ).map { attempt -> attempt.toDomain() }
    }

    override fun attemptsOf(
        orderId: Long,
        statuses: Set<AttemptStatus>,
    ): List<PaymentAttempt> {
        return paymentAttemptJpaRepository
            .findAllByOrderIdAndStatusIn(
                orderId = orderId,
                statuses = statuses,
            ).map { attempt -> attempt.toDomain() }
    }

    override fun lock(id: String): PaymentAttempt? {
        return paymentAttemptJpaRepository.findForUpdate(id)?.toDomain()
    }

    override fun find(id: String): PaymentAttempt? {
        return paymentAttemptJpaRepository.findByIdOrNull(id)?.toDomain()
    }

    override fun move(
        id: String,
        from: Set<AttemptStatus>,
        to: AttemptStatus,
        now: Instant,
    ): Boolean {
        return paymentAttemptQueryRepository.move(
            id = id,
            from = from,
            to = to,
            now = now,
        )
    }

    override fun ready(
        id: String,
        discount: Long,
        amount: Long,
        now: Instant,
    ): Boolean {
        return paymentAttemptQueryRepository.ready(
            id = id,
            discount = discount,
            amount = amount,
            now = now,
        )
    }

    override fun startPaying(
        id: String,
        paymentKey: String,
        now: Instant,
    ) {
        paymentAttemptJpaRepository.startPaying(
            id = id,
            paymentKey = paymentKey,
            now = now,
        )
    }

    override fun touch(
        id: String,
        now: Instant,
    ): Boolean {
        return paymentAttemptJpaRepository.touch(
            id = id,
            statuses = setOf(AttemptStatus.PAYING, AttemptStatus.UNKNOWN),
            now = now,
        ) == 1
    }

    override fun revertUnsent(
        id: String,
        untouchedBefore: Instant,
        now: Instant,
    ): Boolean {
        return paymentAttemptQueryRepository.revertUnsent(
            id = id,
            untouchedBefore = untouchedBefore,
            now = now,
        )
    }

    override fun findStuck(
        updatedBefore: Instant,
        limit: Int,
    ): List<StuckAttempt> {
        return paymentAttemptJpaRepository
            .findAllByStatusInAndUpdatedAtLessThanEqualOrderByUpdatedAt(
                statuses = listOf(AttemptStatus.PAYING, AttemptStatus.UNKNOWN),
                updatedBefore = updatedBefore,
                limit = Limit.of(limit),
            ).map { attempt ->
                StuckAttempt(
                    id = attempt.id,
                    orderId = attempt.orderId,
                    paymentKey = checkNotNull(attempt.paymentKey),
                    amount = checkNotNull(attempt.amount),
                    createdAt = attempt.createdAt,
                )
            }
    }

    override fun approve(
        id: String,
        from: AttemptStatus,
        now: Instant,
    ): Boolean {
        return paymentAttemptQueryRepository.approve(
            id = id,
            from = from,
            now = now,
        )
    }

    override fun ledger(id: String): InternalPayment? {
        return paymentAttemptQueryRepository.ledgers(listOf(id)).firstOrNull()
    }

    override fun ledgers(ids: Collection<String>): Map<String, InternalPayment> {
        return ids
            .chunked(LEDGER_CHUNK_SIZE)
            .flatMap { chunk -> paymentAttemptQueryRepository.ledgers(chunk) }
            .associateBy { ledger -> ledger.attemptId }
    }

    override fun findApprovedBetween(
        from: Instant,
        to: Instant,
    ): List<String> {
        return paymentAttemptJpaRepository.findApprovedBetween(
            from = from,
            to = to,
        )
    }

    override fun findCanceledBetween(
        from: Instant,
        to: Instant,
    ): List<String> {
        return paymentAttemptQueryRepository.canceledBetween(
            from = from,
            to = to,
        )
    }

    override fun netBetween(
        id: String,
        from: Instant,
        to: Instant,
    ): Long {
        return paymentAttemptQueryRepository.netBetween(
            id = id,
            from = from,
            to = to,
        )
    }

    override fun moveByUsage(
        usageId: String,
        from: AttemptStatus,
        to: AttemptStatus,
        now: Instant,
    ) {
        paymentAttemptQueryRepository.moveByUsage(
            usageId = usageId,
            from = from,
            to = to,
            now = now,
        )
    }

    companion object {
        const val LEDGER_CHUNK_SIZE = 1000
    }
}
