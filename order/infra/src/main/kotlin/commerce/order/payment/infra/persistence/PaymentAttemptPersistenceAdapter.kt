package commerce.order.payment.infra.persistence

import commerce.order.common.infra.persistence.forgetCached
import commerce.order.payment.application.port.PaymentAttemptRepository
import commerce.order.payment.domain.AttemptStatus
import commerce.order.payment.domain.PaymentAttempt
import commerce.order.payment.infra.persistence.entity.PaymentAttemptEntity
import commerce.order.payment.infra.persistence.repository.PaymentAttemptJpaRepository
import commerce.order.payment.infra.persistence.repository.PaymentAttemptQueryRepository
import commerce.order.reconciliation.application.dto.StuckAttempt
import commerce.order.reconciliation.domain.OurPayment
import jakarta.persistence.EntityManager
import org.springframework.data.domain.Limit
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Repository
@Transactional
class PaymentAttemptPersistenceAdapter(
    private val attempts: PaymentAttemptJpaRepository,
    private val queries: PaymentAttemptQueryRepository,
    private val entityManager: EntityManager,
) : PaymentAttemptRepository {
    override fun create(id: String, orderId: Long, userCouponId: Long?, usageId: String?, now: Instant) {
        entityManager.persist(
            PaymentAttemptEntity(
                id = id,
                orderId = orderId,
                status = AttemptStatus.RESERVING.name,
                userCouponId = userCouponId,
                usageId = usageId,
                createdAt = now,
                updatedAt = now,
            ),
        )
        entityManager.flush()
    }

    override fun openAttempts(orderId: Long) = attempts.findAllByOrderIdAndStatusNot(orderId, AttemptStatus.CLOSED.name).map { it.toDomain() }

    override fun attemptsOf(orderId: Long, statuses: Set<AttemptStatus>) =
        attempts.findAllByOrderIdAndStatusIn(orderId, statuses.map { it.name }).map { it.toDomain() }

    override fun lock(id: String): PaymentAttempt? {
        entityManager.forgetCached()
        return attempts.findForUpdate(id)?.toDomain()
    }

    override fun find(id: String) = attempts.findByIdOrNull(id)?.toDomain()

    override fun move(id: String, from: Set<AttemptStatus>, to: AttemptStatus, now: Instant) = queries.move(id, from, to, now)

    override fun ready(id: String, discount: Long, amount: Long, now: Instant) = queries.ready(id, discount, amount, now)

    override fun startPaying(id: String, paymentKey: String, now: Instant) {
        attempts.startPaying(id, paymentKey, now)
    }

    override fun paymentKeyOf(id: String): String? = attempts.findPaymentKey(id)

    override fun touch(id: String, now: Instant) {
        attempts.touch(id, now)
    }

    override fun stuck(updatedBefore: Instant) =
        attempts
            .findAllByStatusInAndUpdatedAtLessThanEqualOrderByUpdatedAt(
                listOf(AttemptStatus.PAYING.name, AttemptStatus.UNKNOWN.name),
                updatedBefore,
                Limit.of(200),
            ).map { StuckAttempt(it.id, checkNotNull(it.paymentKey), checkNotNull(it.amount), it.createdAt) }

    override fun approve(id: String, from: AttemptStatus, now: Instant) = queries.approve(id, from, now)

    override fun ledger(id: String): OurPayment? = queries.ledgers(listOf(id)).firstOrNull()

    override fun ledgers(ids: Collection<String>): Map<String, OurPayment> =
        ids.chunked(1000).flatMap { queries.ledgers(it) }.associateBy { it.attemptId }

    override fun approvedBetween(from: Instant, to: Instant): List<String> = attempts.findApprovedBetween(from, to)

    override fun canceledBetween(from: Instant, to: Instant): List<String> = queries.canceledBetween(from, to)

    override fun netBetween(id: String, from: Instant, to: Instant): Long = queries.netBetween(id, from, to)

    override fun moveByUsage(usageId: String, from: AttemptStatus, to: AttemptStatus, now: Instant) {
        queries.moveByUsage(usageId, from, to, now)
    }
}
