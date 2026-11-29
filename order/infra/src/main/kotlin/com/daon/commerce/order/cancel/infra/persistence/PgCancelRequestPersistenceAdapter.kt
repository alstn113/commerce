package com.daon.commerce.order.cancel.infra.persistence

import com.daon.commerce.order.cancel.application.dto.PgCancelRequest
import com.daon.commerce.order.cancel.application.port.PgCancelRequestRepository
import com.daon.commerce.order.cancel.infra.persistence.repository.PgCancelRequestJpaRepository
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Repository
@Transactional
class PgCancelRequestPersistenceAdapter(private val pgCancelRequestJpaRepository: PgCancelRequestJpaRepository) :
    PgCancelRequestRepository {
    override fun record(request: PgCancelRequest): PgCancelRequest {
        pgCancelRequestJpaRepository.insert(
            key = request.key,
            attemptId = request.attemptId,
            paymentKey = request.paymentKey,
            amount = request.amount,
            reason = request.reason,
            requestedAt = request.requestedAt,
        )
        val stored = pgCancelRequestJpaRepository.findByIdOrNull(request.key)
        return checkNotNull(stored) { "pg cancel request ${request.key}" }.toRequest()
    }

    override fun markDone(key: String, now: Instant) {
        pgCancelRequestJpaRepository.markDone(
            key = key,
            now = now,
        )
    }

    override fun discardUnsent(keys: Collection<String>) {
        if (keys.isEmpty()) {
            return
        }
        pgCancelRequestJpaRepository.deleteUnsent(keys)
    }
}
