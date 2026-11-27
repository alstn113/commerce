package commerce.order.payment.infra.persistence

import commerce.order.common.infra.persistence.ts
import commerce.order.payment.domain.PaymentAttempt
import commerce.order.payment.application.port.PaymentAttemptRepository
import commerce.order.payment.domain.AttemptStatus
import commerce.order.reconciliation.application.dto.StuckAttempt
import commerce.order.reconciliation.domain.OurPayment
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant

@Repository
class JdbcPaymentAttemptRepository(private val db: JdbcClient) : PaymentAttemptRepository {
    private val cols = "id, order_id, status, user_coupon_id, usage_id, discount, amount"
    private fun map(rs: ResultSet) = PaymentAttempt(
        rs.getString(1), rs.getLong(2), AttemptStatus.valueOf(rs.getString(3)), rs.getObject(4)?.let { (it as Number).toLong() },
        rs.getString(5), rs.getLong(6), rs.getObject(7)?.let { (it as Number).toLong() },
    )

    override fun create(id: String, orderId: Long, userCouponId: Long?, usageId: String?, now: Instant) {
        db.sql(
            """INSERT INTO payment_attempts(id, order_id, status, user_coupon_id, usage_id, created_at, updated_at)
               VALUES (?, ?, 'RESERVING', ?, ?, ?, ?)""",
        ).params(listOf(id, orderId, userCouponId, usageId, now.ts(), now.ts())).update()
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

    override fun touch(id: String, now: Instant) {
        db.sql("UPDATE payment_attempts SET updated_at = ? WHERE id = ?").params(now.ts(), id).update()
    }

    override fun stuck(updatedBefore: Instant) = db.sql(
        "SELECT id, payment_key, amount, created_at FROM payment_attempts WHERE status IN ('PAYING', 'UNKNOWN') AND updated_at <= ? ORDER BY updated_at LIMIT 200",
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

    override fun ledgers(ids: Collection<String>): Map<String, OurPayment> = ids.chunked(1000).flatMap { chunk ->
        db.sql("SELECT a.id, a.status, a.approved_at, a.amount, $canceledSum) FROM payment_attempts a WHERE a.id IN (:ids)").param("ids", chunk)
            .query { rs, _ -> OurPayment(rs.getString(1), AttemptStatus.valueOf(rs.getString(2)), rs.getTimestamp(3)?.toInstant(), rs.getObject(4)?.let { (it as Number).toLong() }, rs.getLong(5)) }
            .list()
    }.associateBy { it.attemptId }

    override fun approvedBetween(from: Instant, to: Instant): List<String> =
        db.sql("SELECT id FROM payment_attempts WHERE approved_at >= ? AND approved_at < ?").params(from.ts(), to.ts()).query(String::class.java).list().filterNotNull()

    override fun canceledBetween(from: Instant, to: Instant): List<String> = db.sql(
        """SELECT DISTINCT o.active_attempt_id FROM order_units u JOIN orders o ON o.id = u.order_id
           WHERE u.canceled_at >= ? AND u.canceled_at < ? AND o.active_attempt_id IS NOT NULL""",
    ).params(from.ts(), to.ts()).query(String::class.java).list().filterNotNull()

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
