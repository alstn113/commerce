package commerce.order.outbox.infra.persistence

import commerce.order.common.infra.persistence.ts
import commerce.order.outbox.application.dto.EventRow
import commerce.order.outbox.application.dto.OrderEvent
import commerce.order.outbox.application.port.OrderEventRepository
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import tools.jackson.databind.ObjectMapper
import java.time.Instant

@Repository
class JdbcOrderEventRepository(private val db: JdbcClient, private val json: ObjectMapper) : OrderEventRepository {
    override fun record(e: OrderEvent) {
        val payload = mapOf("eventId" to e.eventId, "type" to e.type, "orderId" to e.orderId, "userId" to e.userId,
            "occurredAt" to e.occurredAt.toString(), "data" to e.data)
        db.sql(
            """INSERT INTO order_events(event_id, order_id, user_id, type, payload, status, next_attempt_at, created_at)
               VALUES (?, ?, ?, ?, ?, 'PENDING', ?, ?)""",
        ).params(e.eventId, e.orderId, e.userId, e.type, json.writeValueAsString(payload), e.occurredAt.ts(), e.occurredAt.ts()).update()
    }

    override fun claim(limit: Int, now: Instant, leaseUntil: Instant, token: String): List<EventRow> {
        // 같은 주문에 아직 발행 안 된 앞 사건이 있으면 뒤 사건은 집지 않습니다(주문별 순서). 상태별 두 쿼리(ix_status_id).
        val gate = "AND NOT EXISTS (SELECT 1 FROM order_events p WHERE p.order_id = e.order_id AND p.id < e.id AND p.status <> 'PUBLISHED')"
        fun pick(cond: String, n: Int) = db.sql("SELECT e.id, e.order_id, e.payload, e.attempts FROM order_events e WHERE $cond $gate ORDER BY e.id LIMIT ? FOR UPDATE SKIP LOCKED")
            .params(now.ts(), n).query { rs, _ -> EventRow(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getInt(4)) }.list()
        val expired = pick("e.status = 'SENDING' AND e.lease_until <= ?", limit) // 죽은 작업자의 행이 먼저(앞 사건일 수 있음)
        val rows = expired + pick("e.status = 'PENDING' AND e.next_attempt_at <= ?", limit - expired.size)
        if (rows.isNotEmpty()) {
            db.sql("UPDATE order_events SET status = 'SENDING', lease_token = :t, lease_until = :u WHERE id IN (:ids)")
                .param("t", token).param("u", leaseUntil.ts()).param("ids", rows.map { it.id }).update()
        }
        return rows
    }

    override fun markPublished(id: Long, token: String) {
        db.sql("UPDATE order_events SET status = 'PUBLISHED', attempts = attempts + 1, lease_token = NULL WHERE id = ? AND lease_token = ?").params(id, token).update()
    }

    override fun retry(id: Long, token: String, nextAttemptAt: Instant) {
        db.sql("UPDATE order_events SET status = 'PENDING', attempts = attempts + 1, next_attempt_at = ?, lease_token = NULL WHERE id = ? AND lease_token = ?")
            .params(nextAttemptAt.ts(), id, token).update()
    }

    override fun purgePublished(before: Instant) =
        db.sql("DELETE FROM order_events WHERE status = 'PUBLISHED' AND created_at < ? LIMIT 1000").param(before.ts()).update()
}
