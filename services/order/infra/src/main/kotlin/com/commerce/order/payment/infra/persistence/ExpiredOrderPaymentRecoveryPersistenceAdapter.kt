package com.commerce.order.payment.infra.persistence

import com.commerce.order.payment.application.ExpiredOrderPaymentRecoveryRepository
import com.commerce.order.payment.application.dto.ExpiredOrderPaymentRecovery
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant

@Repository
class ExpiredOrderPaymentRecoveryPersistenceAdapter(private val jdbc: JdbcClient) :
    ExpiredOrderPaymentRecoveryRepository {
    override fun enqueue(attemptId: String, orderId: Long, now: Instant) {
        jdbc
            .sql(
                """
            INSERT INTO expired_order_payment_recoveries (attempt_id, order_id, next_check_at)
            VALUES (:attemptId, :orderId, :now)
            """,
            ).param("attemptId", attemptId)
            .param("orderId", orderId)
            .param("now", Timestamp.from(now))
            .update()
    }

    override fun find(attemptId: String): ExpiredOrderPaymentRecovery? {
        return jdbc
            .sql(
                """
            SELECT attempt_id, order_id, approved_at, missing_checks
            FROM expired_order_payment_recoveries
            WHERE attempt_id = :attemptId
            """,
            ).param("attemptId", attemptId)
            .query { row, _ -> read(row) }
            .optional()
            .orElse(null)
    }

    override fun findDue(now: Instant, limit: Int): List<ExpiredOrderPaymentRecovery> {
        return jdbc
            .sql(
                """
            SELECT attempt_id, order_id, approved_at, missing_checks
            FROM expired_order_payment_recoveries
            WHERE next_check_at <= :now
            ORDER BY next_check_at, attempt_id
            LIMIT :limit
            """,
            ).param("now", Timestamp.from(now))
            .param("limit", limit)
            .query { row, _ -> read(row) }
            .list()
    }

    override fun claim(recovery: ExpiredOrderPaymentRecovery, now: Instant, nextCheckAt: Instant): Boolean {
        val claimed = jdbc
            .sql(
                """
            UPDATE expired_order_payment_recoveries
            SET next_check_at = :nextCheckAt
            WHERE attempt_id = :attemptId AND next_check_at <= :now AND missing_checks = :missingChecks
            """,
            ).param("attemptId", recovery.attemptId)
            .param("missingChecks", recovery.missingChecks)
            .param("now", Timestamp.from(now))
            .param("nextCheckAt", Timestamp.from(nextCheckAt))
            .update()
        return claimed == 1
    }

    override fun deferMissing(
        attemptId: String,
        leaseUntil: Instant,
        nextCheckAt: Instant,
        missingChecks: Int,
    ): Boolean {
        return jdbc
            .sql(
                """
            UPDATE expired_order_payment_recoveries
            SET next_check_at = :nextCheckAt, missing_checks = :missingChecks
            WHERE attempt_id = :attemptId AND next_check_at = :leaseUntil AND approved_at IS NULL
            """,
            ).param("attemptId", attemptId)
            .param("leaseUntil", Timestamp.from(leaseUntil))
            .param("nextCheckAt", Timestamp.from(nextCheckAt))
            .param("missingChecks", missingChecks)
            .update() == 1
    }

    override fun recordApproval(attemptId: String, now: Instant, expedite: Boolean) {
        jdbc
            .sql(
                """
            UPDATE expired_order_payment_recoveries
            SET next_check_at = CASE
                    WHEN approved_at IS NULL AND (next_check_at IS NULL OR (:expedite AND missing_checks > 0)) THEN :now ELSE next_check_at
                END,
                missing_checks = 0, approved_at = COALESCE(approved_at, :now)
            WHERE attempt_id = :attemptId
            """,
            ).param("attemptId", attemptId)
            .param("expedite", expedite)
            .param("now", Timestamp.from(now))
            .update()
    }

    override fun recordBalance(
        attemptId: String,
        leaseUntil: Instant,
        balance: Long,
        now: Instant,
    ): Boolean {
        return jdbc
            .sql(
                """
            UPDATE expired_order_payment_recoveries
            SET observed_balance = :balance, balance_checked_at = :now
            WHERE attempt_id = :attemptId AND next_check_at = :leaseUntil
            """,
            ).param("balance", balance)
            .param("now", Timestamp.from(now))
            .param("attemptId", attemptId)
            .param("leaseUntil", Timestamp.from(leaseUntil))
            .update() == 1
    }

    override fun complete(attemptId: String) {
        jdbc
            .sql(
                """
            UPDATE expired_order_payment_recoveries
            SET next_check_at = NULL
            WHERE attempt_id = :attemptId
            """,
            ).param("attemptId", attemptId)
            .update()
    }

    private fun read(row: ResultSet): ExpiredOrderPaymentRecovery {
        return ExpiredOrderPaymentRecovery(
            attemptId = row.getString("attempt_id"),
            orderId = row.getLong("order_id"),
            missingChecks = row.getInt("missing_checks"),
            approvedAt = row.getTimestamp("approved_at")?.toInstant(),
        )
    }
}
