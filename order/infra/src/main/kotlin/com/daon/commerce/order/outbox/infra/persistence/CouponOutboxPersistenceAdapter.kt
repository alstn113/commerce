package com.daon.commerce.order.outbox.infra.persistence

import com.daon.commerce.order.outbox.application.dto.ClaimedCouponCommand
import com.daon.commerce.order.outbox.application.port.CouponOutboxRepository
import com.daon.commerce.order.outbox.domain.CouponCommand
import com.daon.commerce.order.outbox.domain.CouponCommandType
import com.daon.commerce.order.outbox.infra.coupon.dto.CouponUsageRequest
import com.daon.commerce.order.outbox.infra.persistence.entity.CouponCommandEntity
import com.daon.commerce.order.outbox.infra.persistence.entity.CouponCommandStatus
import com.daon.commerce.order.outbox.infra.persistence.repository.CouponCommandJpaRepository
import com.daon.commerce.order.outbox.infra.persistence.repository.CouponCommandQueryRepository
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.ObjectMapper
import java.time.Instant

@Repository
@Transactional
class CouponOutboxPersistenceAdapter(
    private val couponCommandJpaRepository: CouponCommandJpaRepository,
    private val couponCommandQueryRepository: CouponCommandQueryRepository,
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
            CouponCommandEntity(
                orderId = orderId,
                command = command.type.column,
                usageId = usageId,
                payload = objectMapper.writeValueAsString(CouponUsageRequest.from(command)),
                status = CouponCommandStatus.PENDING,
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
        val expired = couponCommandJpaRepository.pickExpiredLeases(
            now = now,
            limit = limit,
        )
        val due = couponCommandJpaRepository.pickDue(
            now = now,
            limit = limit - expired.size,
        )
        val ids = expired + due
        if (ids.isEmpty()) {
            return emptyList()
        }
        couponCommandJpaRepository.lease(
            ids = ids,
            token = token,
            until = leaseUntil,
        )
        val entitiesById = couponCommandJpaRepository.findAllById(ids).associateBy { entity -> entity.id }
        return ids.map { id -> toClaimed(checkNotNull(entitiesById[id])) }
    }

    private fun toClaimed(entity: CouponCommandEntity): ClaimedCouponCommand {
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

    override fun awaitResult(id: Long, token: String, resultDeadline: Instant): Boolean {
        return couponCommandQueryRepository.awaitResult(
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
        return couponCommandQueryRepository.retry(
            id = id,
            token = token,
            nextAttemptAt = nextAttemptAt,
            why = why,
        )
    }

    override fun fail(id: Long, token: String, result: String): Boolean {
        return couponCommandQueryRepository.fail(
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
            CouponCommandStatus.DONE
        } else {
            CouponCommandStatus.FAILED
        }
        return couponCommandQueryRepository.finish(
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
        return couponCommandQueryRepository.postpone(
            id = id,
            orderId = orderId,
            usageId = usageId,
            command = type.column,
            nextAttemptAt = nextAttemptAt,
            why = why.take(RESULT_MAX_LENGTH),
        )
    }

    override fun attemptsOf(id: Long): Int? {
        return couponCommandQueryRepository.attemptsOf(id)
    }

    companion object {
        const val RESULT_MAX_LENGTH = 200
    }

    override fun purgeClosed(before: Instant, limit: Int): Int {
        return couponCommandJpaRepository.purgeClosed(
            before = before,
            limit = limit,
        )
    }
}
