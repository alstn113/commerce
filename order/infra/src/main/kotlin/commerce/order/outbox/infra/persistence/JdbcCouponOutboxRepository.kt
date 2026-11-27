package commerce.order.outbox.infra.persistence

import commerce.order.cancel.domain.CancelFault
import commerce.order.common.infra.persistence.ts
import commerce.order.outbox.application.dto.OutboxRow
import commerce.order.outbox.application.port.CouponOutboxRepository
import commerce.order.outbox.domain.CouponCommand
import commerce.order.outbox.domain.ReleaseReason
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import tools.jackson.databind.ObjectMapper
import java.time.Instant

/**
 * 쿠폰 명령 outbox. payload JSON 모양은 쿠폰 서비스 API 본문과 같습니다:
 * confirm {discountAmount, seq} / release {reason, seq} / restore {cancelCompletedAt, fault, seq}
 */
@Repository
class JdbcCouponOutboxRepository(private val db: JdbcClient, private val json: ObjectMapper) : CouponOutboxRepository {
    override fun enqueue(orderId: Long, usageId: String, command: CouponCommand, now: Instant) {
        db.sql(
            """INSERT INTO outbox(order_id, command, usage_id, payload, status, next_attempt_at, created_at)
               VALUES (?, ?, ?, ?, 'PENDING', ?, ?)""",
        ).params(orderId, command.name, usageId, json.writeValueAsString(bodyOf(command)), now.ts(), now.ts()).update()
    }

    override fun claim(limit: Int, now: Instant, leaseUntil: Instant, token: String): List<OutboxRow> {
        // 상태별 두 쿼리로 ix_status_id만 타게 합니다(OR 하나면 PK를 처음부터 훑음, V4).
        fun pick(cond: String, n: Int) = db.sql("SELECT id FROM outbox WHERE $cond ORDER BY id LIMIT ? FOR UPDATE SKIP LOCKED")
            .params(now.ts(), n).query(Long::class.java).list()
        val expired = pick("status = 'SENDING' AND lease_until <= ?", limit)
        val ids = expired + pick("status = 'PENDING' AND next_attempt_at <= ?", limit - expired.size)
        if (ids.isEmpty()) return emptyList()
        db.sql("UPDATE outbox SET status = 'SENDING', lease_token = :t, lease_until = :u WHERE id IN (:ids)")
            .param("t", token).param("u", leaseUntil.ts()).param("ids", ids).update()
        return db.sql("SELECT id, order_id, command, usage_id, payload, attempts FROM outbox WHERE id IN (:ids) ORDER BY id").param("ids", ids)
            .query { rs, _ ->
                // 한 행을 못 읽어도 집기 트랜잭션 전체가 롤백되지 않게, 해석 실패는 행에 담아 넘깁니다(릴레이가 그 행만 닫음).
                val parsed = runCatching { commandOf(rs.getString(3), rs.getString(5)) }
                OutboxRow(rs.getLong(1), rs.getLong(2), rs.getString(4), parsed.getOrNull(), rs.getInt(6), parsed.exceptionOrNull()?.toString())
            }.list()
    }

    override fun finish(id: Long, token: String, done: Boolean, result: String) =
        db.sql("UPDATE outbox SET status = ?, attempts = attempts + 1, last_result = ?, lease_token = NULL WHERE id = ? AND lease_token = ?")
            .params(if (done) "DONE" else "FAILED", result.take(200), id, token).update() == 1

    override fun retry(id: Long, token: String, nextAttemptAt: Instant, why: String) = db.sql(
        """UPDATE outbox SET status = 'PENDING', attempts = attempts + 1, next_attempt_at = ?, last_result = ?, lease_token = NULL
           WHERE id = ? AND lease_token = ?""",
    ).params(nextAttemptAt.ts(), why, id, token).update() == 1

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
