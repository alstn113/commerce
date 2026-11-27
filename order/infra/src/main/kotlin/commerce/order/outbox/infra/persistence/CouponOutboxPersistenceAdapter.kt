package commerce.order.outbox.infra.persistence

import commerce.order.cancel.domain.CancelFault
import commerce.order.outbox.application.dto.OutboxRow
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

/**
 * 쿠폰 명령 outbox. payload JSON 모양은 쿠폰 서비스 API 본문과 같습니다:
 * confirm {discountAmount, seq} / release {reason, seq} / restore {cancelCompletedAt, fault, seq}
 */
@Repository
@Transactional
class CouponOutboxPersistenceAdapter(
    private val outbox: OutboxJpaRepository,
    private val queries: OutboxQueryRepository,
    private val entityManager: EntityManager,
    private val json: ObjectMapper,
) : CouponOutboxRepository {
    override fun enqueue(orderId: Long, usageId: String, command: CouponCommand, now: Instant) {
        entityManager.persist(
            OutboxEntity(
                orderId = orderId,
                command = command.name,
                usageId = usageId,
                payload = json.writeValueAsString(bodyOf(command)),
                status = "PENDING",
                nextAttemptAt = now,
                createdAt = now,
            ),
        )
        entityManager.flush()
    }

    override fun claim(limit: Int, now: Instant, leaseUntil: Instant, token: String): List<OutboxRow> {
        val expired = outbox.pickExpiredLeases(now, limit)
        val ids = expired + outbox.pickDue(now, limit - expired.size)
        if (ids.isEmpty()) return emptyList()
        outbox.lease(ids, token, leaseUntil)
        return outbox.findAllByIdInOrderById(ids).map { row ->
            // 한 행을 못 읽어도 집기 트랜잭션 전체가 롤백되지 않게, 해석 실패는 행에 담아 넘깁니다(릴레이가 그 행만 닫음).
            val parsed = runCatching { commandOf(row.command, row.payload) }
            OutboxRow(checkNotNull(row.id), row.orderId, row.usageId, parsed.getOrNull(), row.attempts, parsed.exceptionOrNull()?.toString())
        }
    }

    override fun finish(id: Long, token: String, done: Boolean, result: String) = queries.finish(id, token, if (done) "DONE" else "FAILED", result.take(200))

    override fun retry(id: Long, token: String, nextAttemptAt: Instant, why: String) = queries.retry(id, token, nextAttemptAt, why)

    private fun bodyOf(c: CouponCommand): Map<String, Any?> = when (c) {
        is CouponCommand.Confirm -> mapOf("discountAmount" to c.discountAmount, "seq" to c.seq)
        is CouponCommand.Release -> mapOf("reason" to c.reason.name, "seq" to c.seq)
        is CouponCommand.Restore -> mapOf("cancelCompletedAt" to c.cancelCompletedAt.toString(), "fault" to c.fault.name, "seq" to c.seq)
    }

    private fun commandOf(name: String, payload: String): CouponCommand {
        val n = json.readTree(payload)
        return when (name) {
            "confirm" -> CouponCommand.Confirm(n.required("discountAmount").asLong())
            "release" -> CouponCommand.Release(ReleaseReason.valueOf(n.required("reason").asText()))
            "restore" -> CouponCommand.Restore(Instant.parse(n.required("cancelCompletedAt").asText()), CancelFault.valueOf(n.required("fault").asText()))
            else -> error("unknown command $name")
        }
    }
}
