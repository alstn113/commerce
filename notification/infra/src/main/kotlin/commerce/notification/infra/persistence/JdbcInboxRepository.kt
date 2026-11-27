package commerce.notification.infra.persistence

import commerce.notification.application.port.InboxRepository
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
