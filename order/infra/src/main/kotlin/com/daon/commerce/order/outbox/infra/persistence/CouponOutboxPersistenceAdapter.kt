package com.daon.commerce.order.outbox.infra.persistence

import com.daon.commerce.order.outbox.application.dto.ClaimedCouponCommand
import com.daon.commerce.order.outbox.application.port.CouponOutboxRepository
import com.daon.commerce.order.outbox.domain.CouponCommand
import com.daon.commerce.order.outbox.domain.CouponCommandType
import com.daon.commerce.order.outbox.infra.coupon.dto.CouponUsageRequest
import com.daon.commerce.order.outbox.infra.persistence.entity.OutboxEntity
import com.daon.commerce.order.outbox.infra.persistence.entity.OutboxStatus
import com.daon.commerce.order.outbox.infra.persistence.repository.OutboxJpaRepository
import com.daon.commerce.order.outbox.infra.persistence.repository.OutboxQueryRepository
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.ObjectMapper
import java.time.Instant

@Repository
@Transactional
class CouponOutboxPersistenceAdapter(
    private val outboxJpaRepository: OutboxJpaRepository,
    private val outboxQueryRepository: OutboxQueryRepository,
    private val entityManager: EntityManager,
    private val objectMapper: ObjectMapper,
) : CouponOutboxRepository {
    override fun enqueue(
        orderId: Long,
        usageId: String,
        command: CouponCommand,
        now: Instant,
    ) {
        entityManager.persist(
            OutboxEntity(
                orderId = orderId,
                command = command.type.column,
                usageId = usageId,
                payload = objectMapper.writeValueAsString(CouponUsageRequest.from(command)),
                status = OutboxStatus.PENDING,
                nextAttemptAt = now,
                createdAt = now,
            ),
        )
        entityManager.flush()
    }

    override fun claim(
        limit: Int,
        now: Instant,
        leaseUntil: Instant,
        token: String,
    ): List<ClaimedCouponCommand> {
        val expired = outboxJpaRepository.pickExpiredLeases(
            now = now,
            limit = limit,
        )
        val due = outboxJpaRepository.pickDue(
            now = now,
            limit = limit - expired.size,
        )
        val ids = expired + due
        if (ids.isEmpty()) {
            return emptyList()
        }
        outboxJpaRepository.lease(
            ids = ids,
            token = token,
            until = leaseUntil,
        )
        val entitiesById = outboxJpaRepository.findAllById(ids).associateBy { entity -> entity.id }
        return ids.map { id -> toClaimed(checkNotNull(entitiesById[id])) }
    }

    private fun toClaimed(entity: OutboxEntity): ClaimedCouponCommand {
        val claimed = ClaimedCouponCommand(
            id = checkNotNull(entity.id),
            orderId = entity.orderId,
            usageId = entity.usageId,
            command = null,
            attempts = entity.attempts,
        )
        try {
            val request = objectMapper.readValue(entity.payload, CouponUsageRequest.typeOf(entity.command))
            return claimed.copy(command = request.toCommand())
        } catch (exception: Exception) {
            return claimed.copy(unreadable = exception.toString())
        }
    }

    override fun awaitResult(
        id: Long,
        token: String,
        resultDeadline: Instant,
    ): Boolean {
        return outboxQueryRepository.awaitResult(
            id = id,
            token = token,
            resultDeadline = resultDeadline,
        )
    }

    override fun retry(
        id: Long,
        token: String,
        nextAttemptAt: Instant,
        why: String,
    ): Boolean {
        return outboxQueryRepository.retry(
            id = id,
            token = token,
            nextAttemptAt = nextAttemptAt,
            why = why,
        )
    }

    override fun fail(
        id: Long,
        token: String,
        result: String,
    ): Boolean {
        return outboxQueryRepository.fail(
            id = id,
            token = token,
            result = result.take(RESULT_MAX_LENGTH),
        )
    }

    override fun finish(
        id: Long,
        orderId: Long,
        usageId: String,
        type: CouponCommandType,
        done: Boolean,
        result: String,
    ): Boolean {
        val status = if (done) {
            OutboxStatus.DONE
        } else {
            OutboxStatus.FAILED
        }
        return outboxQueryRepository.finish(
            id = id,
            orderId = orderId,
            usageId = usageId,
            command = type.column,
            status = status,
            result = result.take(RESULT_MAX_LENGTH),
        )
    }

    override fun postpone(
        id: Long,
        orderId: Long,
        usageId: String,
        type: CouponCommandType,
        nextAttemptAt: Instant,
        why: String,
    ): Boolean {
        return outboxQueryRepository.postpone(
            id = id,
            orderId = orderId,
            usageId = usageId,
            command = type.column,
            nextAttemptAt = nextAttemptAt,
            why = why.take(RESULT_MAX_LENGTH),
        )
    }

    override fun attemptsOf(id: Long): Int? {
        return outboxQueryRepository.attemptsOf(id)
    }

    companion object {
        const val RESULT_MAX_LENGTH = 200
    }
}
