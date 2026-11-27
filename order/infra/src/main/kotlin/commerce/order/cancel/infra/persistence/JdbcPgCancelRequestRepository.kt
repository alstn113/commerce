package commerce.order.cancel.infra.persistence

import commerce.order.common.infra.persistence.ts
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class JdbcPgCancelRequestRepository(private val db: JdbcClient) : commerce.order.cancel.application.port.PgCancelRequestRepository {
    override fun recordIfAbsent(r: commerce.order.cancel.application.dto.PgCancelRequest): commerce.order.cancel.application.dto.PgCancelRequest {
        try {
            db.sql(
                """INSERT INTO pg_cancel_requests(idempotency_key, attempt_id, payment_key, amount, reason, first_sent_at)
                   VALUES (?, ?, ?, ?, ?, ?)""",
            ).params(r.key, r.attemptId, r.paymentKey, r.amount, r.reason, r.firstSentAt.ts()).update()
            return r
        } catch (e: org.springframework.dao.DuplicateKeyException) {
            return db.sql("SELECT idempotency_key, attempt_id, payment_key, amount, reason, first_sent_at FROM pg_cancel_requests WHERE idempotency_key = ?")
                .param(r.key).query { rs, _ ->
                    commerce.order.cancel.application.dto.PgCancelRequest(rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getString(5), rs.getTimestamp(6).toInstant())
                }.single()
        }
    }

    override fun markDone(key: String, now: Instant) {
        db.sql("UPDATE pg_cancel_requests SET completed_at = COALESCE(completed_at, ?) WHERE idempotency_key = ?").params(now.ts(), key).update()
    }
}
