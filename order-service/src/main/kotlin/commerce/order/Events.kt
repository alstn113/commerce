package commerce.order

import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.util.UUID
import java.util.concurrent.TimeUnit

const val ORDER_EVENTS_TOPIC = "order-events"

/** 주문 상태를 바꾸는 트랜잭션 안에서 부릅니다. 상태 변경과 사건이 함께 커밋되거나 함께 사라집니다. */
@Component
class Events(private val db: JdbcClient, private val clock: Clock, private val json: ObjectMapper) {
    fun record(orderId: Long, type: String, data: Map<String, Any?> = emptyMap()) {
        val now = clock.instant()
        val userId = db.sql("SELECT user_id FROM orders WHERE id = ?").param(orderId).query(Long::class.java).single()
        val eventId = UUID.randomUUID().toString()
        val payload = mapOf(
            "eventId" to eventId, "type" to type, "orderId" to orderId, "userId" to userId,
            "occurredAt" to now.toString(), "data" to data,
        )
        db.sql(
            """INSERT INTO order_events(event_id, order_id, user_id, type, payload, status, next_attempt_at, created_at)
               VALUES (?, ?, ?, ?, ?, 'PENDING', ?, ?)""",
        ).params(eventId, orderId, userId, type, json.writeValueAsString(payload), now.ts(), now.ts()).update()
    }
}

/** 발행 포트. 운영은 Kafka, 테스트는 장애를 끼운 감싸기. */
interface EventPublisher {
    /** 브로커가 받았다고 답할 때까지 기다립니다(acks=all). 실패하면 예외. */
    fun publish(key: String, value: String)
}

@Component
class KafkaEventPublisher(private val kafka: KafkaTemplate<String, String>) : EventPublisher {
    override fun publish(key: String, value: String) {
        kafka.send(ORDER_EVENTS_TOPIC, key, value).get(5, TimeUnit.SECONDS)
    }
}

/**
 * 사건 릴레이. 쿠폰 릴레이와 같은 "집기(임대) → 발행 → 기록" 구조라 발행 중에 DB 커넥션을 쥐지 않습니다.
 *
 * **주문별 순서:** 키 = orderId라 같은 주문은 같은 파티션에 들어가 그 안에서 순서가 지켜집니다.
 * 다만 보내는 순서가 뒤집히면 소용없으므로, 같은 주문에 아직 발행 안 된 앞 사건이 있으면 뒤 사건은 집지 않습니다.
 * 앞 사건 발행이 실패해도 막히는 것은 그 주문뿐이고 다른 주문은 계속 나갑니다. 그래서 작업자를 늘려도 순서가 안전합니다.
 *
 * 전달 보장은 "적어도 한 번"입니다. 발행은 됐는데 기록 전에 죽으면 임대가 끝난 뒤 다시 발행합니다. 받는 쪽이 eventId로 중복을 버립니다.
 */
@Component
class EventRelay(
    private val db: JdbcClient,
    private val clock: Clock,
    private val publisher: EventPublisher,
    private val tx: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    private data class Row(val id: Long, val orderId: Long, val payload: String, val attempts: Int, val token: String)

    fun relayOnce(limit: Int = 50): Int {
        val rows = claim(limit)
        var failures = 0
        rows.forEach { row ->
            // 연속 3번 실패면 브로커 장애로 보고 이번 회차의 나머지는 시도하지 않습니다(각각 시간 초과를 기다리며 스케줄러를 붙잡지 않게).
            val ok = if (failures >= 3) false else try {
                publisher.publish(row.orderId.toString(), row.payload); failures = 0; true
            } catch (e: Exception) {
                failures++
                log.warn("event {} publish failed, retry later", row.id, e); false
            }
            if (!ok && row.attempts + 1 >= 10) log.error("ALERT event {} order={} failed {} times; later events of this order are waiting", row.id, row.orderId, row.attempts + 1)
            runCatching { record(row, ok) }.onFailure { log.warn("event {} record failed, lease will expire and it will be resent", row.id, it) }
        }
        return rows.size
    }

    /** 오래된 발행 완료 행 정리. 쌓이면 집기 쿼리가 훑을 행이 계속 늘어납니다. */
    fun purgePublished(olderThan: Duration = Duration.ofDays(7)): Int =
        db.sql("DELETE FROM order_events WHERE status = 'PUBLISHED' AND created_at < ? LIMIT 1000")
            .param(clock.instant().minus(olderThan).ts()).update()

    private fun record(row: Row, ok: Boolean) {
            tx.execute {
                if (ok) {
                    db.sql("UPDATE order_events SET status = 'PUBLISHED', attempts = attempts + 1, lease_token = NULL WHERE id = ? AND lease_token = ?")
                        .params(row.id, row.token).update()
                } else {
                    val backoff = Duration.ofSeconds(minOf(60L, 1L shl minOf(row.attempts, 6)))
                    db.sql(
                        """UPDATE order_events SET status = 'PENDING', attempts = attempts + 1, next_attempt_at = ?, lease_token = NULL
                           WHERE id = ? AND lease_token = ?""",
                    ).params(clock.instant().plus(backoff).ts(), row.id, row.token).update()
                }
            }
    }

    private fun claim(limit: Int): List<Row> = tx.execute {
        val now = clock.instant()
        val token = UUID.randomUUID().toString()
        val rows = db.sql(
            """SELECT e.id, e.order_id, e.payload, e.attempts FROM order_events e
               WHERE ((e.status = 'PENDING' AND e.next_attempt_at <= ?) OR (e.status = 'SENDING' AND e.lease_until <= ?))
                 AND NOT EXISTS (SELECT 1 FROM order_events p WHERE p.order_id = e.order_id AND p.id < e.id AND p.status <> 'PUBLISHED')
               ORDER BY e.id LIMIT ? FOR UPDATE SKIP LOCKED""",
        ).params(now.ts(), now.ts(), limit).query { rs, _ -> Row(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getInt(4), token) }.list()
        if (rows.isNotEmpty()) {
            db.sql("UPDATE order_events SET status = 'SENDING', lease_token = :t, lease_until = :u WHERE id IN (:ids)")
                .param("t", token).param("u", now.plus(OutboxRelay.LEASE).ts()).param("ids", rows.map { it.id }).update()
        }
        rows
    }!!
}
