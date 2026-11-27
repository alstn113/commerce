package commerce.order.cancel.infra.persistence

import commerce.order.cancel.application.dto.PgCancelRequest
import commerce.order.cancel.application.port.PgCancelRequestRepository
import commerce.order.cancel.infra.persistence.repository.PgCancelRequestJpaRepository
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Repository
@Transactional
class PgCancelRequestPersistenceAdapter(private val pgCancelRequestJpaRepository: PgCancelRequestJpaRepository) :
    PgCancelRequestRepository {
    override fun recordIfAbsent(request: PgCancelRequest): PgCancelRequest {
        pgCancelRequestJpaRepository.insertIfAbsent(
            key = request.key,
            attemptId = request.attemptId,
            paymentKey = request.paymentKey,
            amount = request.amount,
            reason = request.reason,
            firstSentAt = request.firstSentAt,
        )
        val stored = pgCancelRequestJpaRepository.findByIdOrNull(request.key)
        return checkNotNull(stored) { "pg cancel request ${request.key}" }.toRequest()
    }

    override fun markDone(
        key: String,
        now: Instant,
    ) {
        pgCancelRequestJpaRepository.markDone(
            key = key,
            now = now,
        )
    }
}
