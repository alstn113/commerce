package com.commerce.order.outbox.infra.persistence

import com.commerce.order.outbox.application.CouponCommandStored
import com.commerce.order.outbox.application.CouponOutboxRepository
import com.commerce.order.outbox.application.dto.ClaimedCouponCommand
import com.commerce.order.outbox.domain.CouponCommand
import com.commerce.order.outbox.domain.CouponCommandReference
import com.commerce.order.outbox.infra.coupon.dto.CouponUsageRequest
import com.commerce.order.outbox.infra.persistence.entity.CouponCommandStatus
import com.commerce.order.outbox.infra.persistence.entity.CouponUsageCommandEntity
import com.commerce.order.outbox.infra.persistence.repository.CouponUsageCommandJpaRepository
import com.commerce.order.outbox.infra.persistence.repository.CouponUsageCommandQueryRepository
import jakarta.persistence.EntityManager
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.ObjectMapper
import java.time.Instant

@Repository
@Transactional
class CouponOutboxPersistenceAdapter(
    private val couponUsageCommandJpaRepository: CouponUsageCommandJpaRepository,
    private val couponUsageCommandQueryRepository: CouponUsageCommandQueryRepository,
    private val entityManager: EntityManager,
    private val objectMapper: ObjectMapper,
    private val applicationEventPublisher: ApplicationEventPublisher,
) : CouponOutboxRepository {
    override fun enqueue(
        orderId: Long,
        usageId: String,
        command: CouponCommand,
        now: Instant,
    ) {
        entityManager.persist(
            CouponUsageCommandEntity(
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
        applicationEventPublisher.publishEvent(CouponCommandStored())
    }

    override fun claim(
        limit: Int,
        now: Instant,
        leaseUntil: Instant,
        token: String,
    ): List<ClaimedCouponCommand> {
        val expired = couponUsageCommandJpaRepository.pickExpiredLeases(
            now = now,
            limit = limit,
        )
        val due = couponUsageCommandJpaRepository.pickDue(
            now = now,
            limit = limit - expired.size,
        )
        val ids = expired + due
        if (ids.isEmpty()) {
            return emptyList()
        }
        couponUsageCommandJpaRepository.lease(
            ids = ids,
            token = token,
            until = leaseUntil,
        )
        val entitiesById = couponUsageCommandJpaRepository.findAllById(ids).associateBy { entity -> entity.id }
        return ids.map { id -> toClaimed(checkNotNull(entitiesById[id])) }
    }

    private fun toClaimed(entity: CouponUsageCommandEntity): ClaimedCouponCommand {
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
        return couponUsageCommandQueryRepository.awaitResult(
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
        return couponUsageCommandQueryRepository.retry(
            id = id,
            token = token,
            nextAttemptAt = nextAttemptAt,
            why = why,
        )
    }

    override fun fail(id: Long, token: String, result: String): Boolean {
        return couponUsageCommandQueryRepository.fail(
            id = id,
            token = token,
            result = result.take(RESULT_MAX_LENGTH),
        )
    }

    override fun finish(reference: CouponCommandReference, done: Boolean, result: String): Boolean {
        val status = if (done) {
            CouponCommandStatus.DONE
        } else {
            CouponCommandStatus.FAILED
        }
        return couponUsageCommandQueryRepository.finish(
            reference = reference,
            status = status,
            result = result.take(RESULT_MAX_LENGTH),
        )
    }

    override fun postpone(reference: CouponCommandReference, nextAttemptAt: Instant, why: String): Boolean {
        return couponUsageCommandQueryRepository.postpone(
            reference = reference,
            nextAttemptAt = nextAttemptAt,
            why = why.take(RESULT_MAX_LENGTH),
        )
    }

    override fun attemptsOf(id: Long): Int? {
        return couponUsageCommandQueryRepository.attemptsOf(id)
    }

    companion object {
        const val RESULT_MAX_LENGTH = 200
    }

    override fun purgeClosed(before: Instant, limit: Int): Int {
        return couponUsageCommandJpaRepository.purgeClosed(
            before = before,
            limit = limit,
        )
    }
}
