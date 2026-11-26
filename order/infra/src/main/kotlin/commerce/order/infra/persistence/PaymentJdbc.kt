package commerce.order.infra.persistence

import com.fasterxml.jackson.databind.ObjectMapper
import commerce.order.application.Attempt
import commerce.order.application.CouponOutboxRepository
import commerce.order.application.EventRow
import commerce.order.application.OrderEvent
import commerce.order.application.OrderEventRepository
import commerce.order.application.OutboxRow
import commerce.order.application.PaymentAttemptRepository
import commerce.order.application.StuckAttempt
import commerce.order.domain.AttemptStatus
import commerce.order.domain.CancelFault
import commerce.order.domain.CouponCommand
import commerce.order.domain.OurPayment
import commerce.order.domain.ReleaseReason
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant

@Repository
class JdbcPaymentAttemptRepository(private val db: JdbcClient) : PaymentAttemptRepository {
    private val cols = "id, order_id, status, user_coupon_id, usage_id, discount, amount"
    private fun map(rs: ResultSet) = Attempt(
        rs.getString(1), rs.getLong(2), AttemptStatus.valueOf(rs.getString(3)), rs.getObject(4)?.let { (it as Number).toLong() },
        rs.getString(5), rs.getLong(6), rs.getObject(7)?.let { (it as Number).toLong() },
    )

    override fun create(id: String, orderId: Long, userCouponId: Long?, usageId: String?, now: Instant) {
        db.sql(
            """INSERT INTO payment_attempts(id, order_id, status, user_coupon_id, usage_id, created_at, updated_at)
               VALUES (?, ?, 'RESERVING', ?, ?, ?, ?)""",
        ).params(id, orderId, userCouponId, usageId, now.ts(), now.ts()).update()
    }

    override fun openAttempts(orderId: Long) =
        db.sql("SELECT $cols FROM payment_attempts WHERE order_id = ? AND status <> 'CLOSED'").param(orderId).query { rs, _ -> map(rs) }.list()

    override fun attemptsOf(orderId: Long, statuses: Set<AttemptStatus>) =
        db.sql("SELECT $cols FROM payment_attempts WHERE order_id = :o AND status IN (:s)").param("o", orderId).param("s", statuses.map { it.name })
            .query { rs, _ -> map(rs) }.list()

    override fun lock(id: String) = db.sql("SELECT $cols FROM payment_attempts WHERE id = ? FOR UPDATE").param(id).query { rs, _ -> map(rs) }.optional().orElse(null)
    override fun find(id: String) = db.sql("SELECT $cols FROM payment_attempts WHERE id = ?").param(id).query { rs, _ -> map(rs) }.optional().orElse(null)

    override fun move(id: String, from: Set<AttemptStatus>, to: AttemptStatus, now: Instant) =
        db.sql("UPDATE payment_attempts SET status = :to, updated_at = :t WHERE id = :id AND status IN (:from)")
            .param("to", to.name).param("t", now.ts()).param("id", id).param("from", from.map { it.name }).update() == 1

    override fun ready(id: String, discount: Long, amount: Long, now: Instant) =
        db.sql("UPDATE payment_attempts SET status = 'READY', discount = ?, amount = ?, updated_at = ? WHERE id = ? AND status = 'RESERVING'")
            .params(discount, amount, now.ts(), id).update() == 1

    override fun startPaying(id: String, paymentKey: String, now: Instant) {
        db.sql("UPDATE payment_attempts SET status = 'PAYING', payment_key = ?, updated_at = ? WHERE id = ?").params(paymentKey, now.ts(), id).update()
    }

    override fun paymentKeyOf(id: String): String? =
        db.sql("SELECT payment_key FROM payment_attempts WHERE id = ?").param(id).query(String::class.java).optional().orElse(null)

    override fun stuck(updatedBefore: Instant) = db.sql(
        "SELECT id, payment_key, amount, created_at FROM payment_attempts WHERE status IN ('PAYING', 'UNKNOWN') AND updated_at <= ?",
    ).param(updatedBefore.ts()).query { rs, _ -> StuckAttempt(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getTimestamp(4).toInstant()) }.list()

    override fun approve(id: String, from: AttemptStatus, now: Instant) =
        db.sql("UPDATE payment_attempts SET status = 'APPROVED', approved_at = ?, updated_at = ? WHERE id = ? AND status = ?")
            .params(now.ts(), now.ts(), id, from.name).update() == 1

    // 취소 누계 = 이 시도로 결제한 주문의 취소된 수량 실결제액 합
    private val canceledSum = "(SELECT COALESCE(SUM(u.paid), 0) FROM orders o JOIN order_units u ON u.order_id = o.id WHERE o.active_attempt_id = a.id AND u.canceled_at IS NOT NULL"

    override fun ledger(id: String): OurPayment? = db.sql(
        "SELECT a.id, a.status, a.approved_at, a.amount, $canceledSum) FROM payment_attempts a WHERE a.id = ?",
    ).param(id).query { rs, _ ->
        OurPayment(rs.getString(1), AttemptStatus.valueOf(rs.getString(2)), rs.getTimestamp(3)?.toInstant(), rs.getObject(4)?.let { (it as Number).toLong() }, rs.getLong(5))
    }.optional().orElse(null)

    override fun approvedBetween(from: Instant, to: Instant): List<String> =
        db.sql("SELECT id FROM payment_attempts WHERE approved_at >= ? AND approved_at < ?").params(from.ts(), to.ts()).query(String::class.java).list()

    override fun canceledBetween(from: Instant, to: Instant): List<String> = db.sql(
        """SELECT DISTINCT o.active_attempt_id FROM order_units u JOIN orders o ON o.id = u.order_id
           WHERE u.canceled_at >= ? AND u.canceled_at < ? AND o.active_attempt_id IS NOT NULL""",
    ).params(from.ts(), to.ts()).query(String::class.java).list()

    override fun netBetween(id: String, from: Instant, to: Instant): Long = db.sql(
        """SELECT (CASE WHEN a.approved_at >= ? AND a.approved_at < ? THEN a.amount ELSE 0 END)
                - (SELECT COALESCE(SUM(u.paid), 0) FROM orders o JOIN order_units u ON u.order_id = o.id
                   WHERE o.active_attempt_id = a.id AND u.canceled_at >= ? AND u.canceled_at < ?)
           FROM payment_attempts a WHERE a.id = ?""",
    ).params(from.ts(), to.ts(), from.ts(), to.ts(), id).query(Long::class.java).optional().orElse(0L)

    override fun moveByUsage(usageId: String, from: AttemptStatus, to: AttemptStatus, now: Instant) {
        db.sql("UPDATE payment_attempts SET status = ?, updated_at = ? WHERE usage_id = ? AND status = ?").params(to.name, now.ts(), usageId, from.name).update()
    }
}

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

@Repository
class JdbcReconciliationRepository(private val db: JdbcClient) : commerce.order.application.ReconciliationRepository {
    override fun startRun(kind: String, from: Instant, to: Instant, now: Instant): Long {
        db.sql("INSERT INTO reconciliation_runs(kind, window_from, window_to, started_at) VALUES (?, ?, ?, ?)").params(kind, from.ts(), to.ts(), now.ts()).update()
        return db.lastId()
    }

    override fun addItem(runId: Long, item: commerce.order.application.ReconItem, now: Instant) {
        db.sql("INSERT INTO reconciliation_items(run_id, attempt_id, issue, ours, pg, action, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)")
            .params(runId, item.attemptId, item.issue.name, item.ours.take(500), item.pg.take(500), item.action.take(200), now.ts()).update()
    }

    override fun finishRun(runId: Long, checked: Int, mismatched: Int, summary: String, now: Instant) {
        db.sql("UPDATE reconciliation_runs SET finished_at = ?, checked = ?, mismatched = ?, summary = ? WHERE id = ?")
            .params(now.ts(), checked, mismatched, summary.take(500), runId).update()
    }
}

@Repository
class JdbcPgCancelRequestRepository(private val db: JdbcClient) : commerce.order.application.PgCancelRequestRepository {
    override fun recordIfAbsent(r: commerce.order.application.PgCancelRequest): commerce.order.application.PgCancelRequest {
        try {
            db.sql(
                """INSERT INTO pg_cancel_requests(idempotency_key, attempt_id, payment_key, amount, reason, first_sent_at)
                   VALUES (?, ?, ?, ?, ?, ?)""",
            ).params(r.key, r.attemptId, r.paymentKey, r.amount, r.reason, r.firstSentAt.ts()).update()
            return r
        } catch (e: org.springframework.dao.DuplicateKeyException) {
            return db.sql("SELECT idempotency_key, attempt_id, payment_key, amount, reason, first_sent_at FROM pg_cancel_requests WHERE idempotency_key = ?")
                .param(r.key).query { rs, _ ->
                    commerce.order.application.PgCancelRequest(rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getString(5), rs.getTimestamp(6).toInstant())
                }.single()
        }
    }

    override fun markDone(key: String, now: Instant) {
        db.sql("UPDATE pg_cancel_requests SET completed_at = COALESCE(completed_at, ?) WHERE idempotency_key = ?").params(now.ts(), key).update()
    }
}
