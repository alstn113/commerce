package commerce.notification.infra.persistence

import commerce.notification.application.InboxRepository
import commerce.notification.application.NotificationRepository
import commerce.notification.application.NotificationView
import commerce.notification.application.PendingNotification
import commerce.notification.domain.NotificationStatus
import commerce.notification.domain.OrderEvent
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Instant

private fun Instant.ts(): Timestamp = Timestamp.from(this)

@Repository
class JdbcInboxRepository(private val db: JdbcClient) : InboxRepository {
    override fun insertIfNew(e: OrderEvent, receivedAt: Instant): Boolean = try {
        db.sql("INSERT INTO inbox(event_id, order_id, type, occurred_at, received_at) VALUES (?, ?, ?, ?, ?)")
            .params(e.eventId, e.orderId, e.type, e.occurredAt.ts(), receivedAt.ts()).update() == 1
    } catch (dup: DuplicateKeyException) {
        false // MySQL은 이 문장만 실패시키고 트랜잭션은 살아 있음
    }

    override fun purge(before: Instant, limit: Int) =
        db.sql("DELETE FROM inbox WHERE received_at < ? LIMIT ?").params(before.ts(), limit).update()
}

@Repository
class JdbcNotificationRepository(private val db: JdbcClient) : NotificationRepository {
    override fun insert(e: OrderEvent, message: String, now: Instant) {
        db.sql(
            """INSERT INTO notifications(event_id, user_id, order_id, type, message, status, next_attempt_at, occurred_at)
               VALUES (?, ?, ?, ?, ?, 'PENDING', ?, ?)""",
        ).params(e.eventId, e.userId, e.orderId, e.type, message, now.ts(), e.occurredAt.ts()).update()
    }

    override fun claim(limit: Int, now: Instant, leaseUntil: Instant, token: String): List<PendingNotification> {
        // 상태별 두 쿼리: OR 하나로 쓰면 PK를 처음부터 훑습니다(ix_status_id).
        fun pick(cond: String, n: Int) = db.sql("SELECT id, user_id, message, attempts, occurred_at, order_id FROM notifications WHERE $cond ORDER BY id LIMIT ? FOR UPDATE SKIP LOCKED")
            .params(now.ts(), n).query { rs, _ -> PendingNotification(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getInt(4), rs.getTimestamp(5)?.toInstant(), rs.getLong(6)) }.list()
        val expired = pick("status = 'SENDING' AND lease_until <= ?", limit)
        val rows = expired + pick("status = 'PENDING' AND next_attempt_at <= ?", limit - expired.size)
        if (rows.isNotEmpty()) {
            db.sql("UPDATE notifications SET status = 'SENDING', lease_token = :t, lease_until = :u WHERE id IN (:ids)")
                .param("t", token).param("u", leaseUntil.ts()).param("ids", rows.map { it.id }).update()
        }
        return rows
    }

    override fun markSent(id: Long, token: String, now: Instant) =
        db.sql("UPDATE notifications SET status = 'SENT', attempts = attempts + 1, sent_at = ?, lease_token = NULL WHERE id = ? AND lease_token = ?")
            .params(now.ts(), id, token).update() == 1

    override fun markFailed(id: Long, token: String, status: NotificationStatus, nextAttemptAt: Instant, error: String) =
        db.sql(
            """UPDATE notifications SET status = ?, attempts = attempts + 1, next_attempt_at = ?, last_error = ?, lease_token = NULL
               WHERE id = ? AND lease_token = ?""",
        ).params(status.name, nextAttemptAt.ts(), error, id, token).update() == 1

    override fun listByUser(userId: Long) =
        db.sql("SELECT id, order_id, type, message, status FROM notifications WHERE user_id = ? ORDER BY id").param(userId)
            .query { rs, _ -> NotificationView(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5)) }.list()

    override fun hasNewer(id: Long, orderId: Long) =
        db.sql("SELECT 1 FROM notifications WHERE order_id = ? AND id > ? LIMIT 1").params(orderId, id).query(Int::class.java).optional().isPresent

    override fun purgeFinished(before: Instant, limit: Int) =
        db.sql("DELETE FROM notifications WHERE status IN ('SENT', 'DEAD') AND next_attempt_at < ? LIMIT ?").params(before.ts(), limit).update()
}
