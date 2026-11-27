package commerce.order.outbox.infra.persistence

import commerce.order.common.domain.CancelFault
import commerce.order.outbox.application.dto.ClaimedCouponCommand
import commerce.order.outbox.application.port.CouponOutboxRepository
import commerce.order.outbox.domain.CouponCommand
import commerce.order.outbox.domain.ReleaseReason
import commerce.order.outbox.infra.persistence.entity.OutboxEntity
import commerce.order.outbox.infra.persistence.repository.OutboxJpaRepository
import commerce.order.outbox.infra.persistence.repository.OutboxQueryRepository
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
                command = command.name,
                usageId = usageId,
                payload = objectMapper.writeValueAsString(bodyOf(command)),
                status = PENDING,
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
        val parsed = runCatching {
            commandOf(
                name = entity.command,
                payload = entity.payload,
            )
        }
        return ClaimedCouponCommand(
            id = checkNotNull(entity.id),
            orderId = entity.orderId,
            usageId = entity.usageId,
            command = parsed.getOrNull(),
            attempts = entity.attempts,
            unreadable = parsed.exceptionOrNull()?.toString(),
        )
    }

    override fun finish(
        id: Long,
        token: String,
        done: Boolean,
        result: String,
    ): Boolean {
        val status = if (done) {
            DONE
        } else {
            FAILED
        }
        return outboxQueryRepository.finish(
            id = id,
            token = token,
            status = status,
            result = result.take(RESULT_MAX_LENGTH),
        )
    }

    override fun postpone(
        id: Long,
        token: String,
        nextAttemptAt: Instant,
        why: String,
    ): Boolean {
        return outboxQueryRepository.postpone(
            id = id,
            token = token,
            nextAttemptAt = nextAttemptAt,
            why = why,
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

    private fun bodyOf(command: CouponCommand): Map<String, Any?> {
        return when (command) {
            is CouponCommand.Confirm -> mapOf(
                "discountAmount" to command.discountAmount,
                "seq" to command.sequence,
            )

            is CouponCommand.Release -> mapOf(
                "reason" to command.reason.name,
                "seq" to command.sequence,
            )

            is CouponCommand.Restore -> mapOf(
                "cancelCompletedAt" to command.cancelCompletedAt.toString(),
                "fault" to command.fault.name,
                "seq" to command.sequence,
            )
        }
    }

    private fun commandOf(
        name: String,
        payload: String,
    ): CouponCommand {
        val node = objectMapper.readTree(payload)
        return when (name) {
            "confirm" -> CouponCommand.Confirm(node.required("discountAmount").asLong())

            "release" -> CouponCommand.Release(ReleaseReason.valueOf(node.required("reason").asText()))

            "restore" -> CouponCommand.Restore(
                cancelCompletedAt = Instant.parse(node.required("cancelCompletedAt").asText()),
                fault = CancelFault.valueOf(node.required("fault").asText()),
            )

            else -> error("unknown command $name")
        }
    }

    companion object {
        const val PENDING = "PENDING"
        const val DONE = "DONE"
        const val FAILED = "FAILED"
        const val RESULT_MAX_LENGTH = 200
    }
}
