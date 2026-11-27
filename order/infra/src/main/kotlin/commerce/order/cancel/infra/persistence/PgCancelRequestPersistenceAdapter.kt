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
class PgCancelRequestPersistenceAdapter(private val requests: PgCancelRequestJpaRepository) : PgCancelRequestRepository {
    override fun recordIfAbsent(r: PgCancelRequest): PgCancelRequest {
        requests.insertIfAbsent(r.key, r.attemptId, r.paymentKey, r.amount, r.reason, r.firstSentAt)
        return checkNotNull(requests.findByIdOrNull(r.key)) { "pg cancel request ${r.key}" }.toRequest()
    }

    override fun markDone(key: String, now: Instant) {
        requests.markDone(key, now)
    }
}
