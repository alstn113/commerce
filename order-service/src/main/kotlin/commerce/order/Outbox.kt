package commerce.order

import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration

/** 주문 상태를 바꾸는 트랜잭션 안에서 부릅니다. 상태 변경과 "쿠폰에 알릴 일"이 함께 커밋되거나 함께 사라집니다. */
@Component
class Outbox(private val db: JdbcClient, private val clock: Clock, private val json: ObjectMapper) {
    fun enqueue(orderId: Long, command: String, usageId: String, payload: Map<String, Any?>) {
        val now = clock.instant()
        db.sql(
            """INSERT INTO outbox(order_id, command, usage_id, payload, status, next_attempt_at, created_at)
               VALUES (?, ?, ?, ?, 'PENDING', ?, ?)""",
        ).params(orderId, command, usageId, json.writeValueAsString(payload), now.ts(), now.ts()).update()
    }
}

/**
 * outbox를 SKIP LOCKED로 집어 쿠폰 서비스에 HTTP로 보냅니다. 릴레이를 여러 개 띄워도 같은 행을 두 번 집지 않습니다.
 * 보내는 동안 행 잠금을 쥐고, 응답에 따른 주문 쪽 후속 처리(시도 종료·이행 보류)를 같은 트랜잭션에 커밋합니다.
 * shortcut: HTTP 동안 트랜잭션을 열어 둠. 지연이 길어지면 "집기(lease) → 커밋 → 보내기 → 결과 기록" 두 단계로 나눕니다.
 */
@Component
class OutboxRelay(
    private val db: JdbcClient,
    private val clock: Clock,
    private val json: ObjectMapper,
    private val coupon: CouponClient,
    private val tx: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    private data class Row(val id: Long, val orderId: Long, val command: String, val usageId: String, val payload: String, val attempts: Int)

    fun relayOnce(limit: Int = 20): Int = tx.execute {
        val rows = db.sql(
            """SELECT id, order_id, command, usage_id, payload, attempts FROM outbox
               WHERE status = 'PENDING' AND next_attempt_at <= ? ORDER BY id LIMIT ? FOR UPDATE SKIP LOCKED""",
        ).params(clock.instant().ts(), limit).query { rs, _ ->
            Row(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getInt(6))
        }.list()
        rows.forEach(::deliver)
        rows.size
    }!!

    @Suppress("UNCHECKED_CAST")
    private fun deliver(row: Row) {
        val payload = json.readValue(row.payload, Map::class.java) as Map<String, Any?>
        val res = try {
            coupon.post("/internal/usages/${row.usageId}/${row.command}", payload)
        } catch (e: CouponUnavailableException) {
            return retry(row, "unavailable")
        }
        when {
            res.ok -> {
                finish(row, "DONE", res)
                when (row.command) {
                    "release" -> db.sql("UPDATE payment_attempts SET status = 'CLOSED', updated_at = ? WHERE usage_id = ? AND status = 'RELEASING'")
                        .params(clock.instant().ts(), row.usageId).update()
                    "restore" -> db.sql("UPDATE orders SET coupon_result = ? WHERE id = ?")
                        .params(res.body["result"], row.orderId).update()
                }
            }
            // 425: 확정 결과가 아직 없음(51 §3-4). 5xx: 일시 장애. 둘 다 같은 내용으로 나중에 다시 보냅니다.
            res.status == 425 || res.status >= 500 -> retry(row, "${res.status} ${res.body["code"]}")
            row.command == "confirm" && res.status == 422 -> {
                // 51 §4-3: 승인은 됐는데 쿠폰 확정이 거절됨 = 주문 서비스 버그 신호. 이행을 멈추고 승인 취소로 넘깁니다.
                finish(row, "FAILED", res)
                db.sql("UPDATE orders SET status = 'HOLD' WHERE id = ? AND status = 'PAID'").param(row.orderId).update()
                log.error("ALERT confirm rejected order={} usage={} body={}", row.orderId, row.usageId, res.body)
            }
            else -> {
                finish(row, "FAILED", res)
                log.error("ALERT outbox {} failed order={} usage={} {} {}", row.command, row.orderId, row.usageId, res.status, res.body)
            }
        }
    }

    private fun finish(row: Row, status: String, res: CouponResponse) {
        db.sql("UPDATE outbox SET status = ?, attempts = attempts + 1, last_result = ? WHERE id = ?")
            .params(status, "${res.status} ${res.body}".take(200), row.id).update()
    }

    private fun retry(row: Row, why: String) {
        val backoff = Duration.ofSeconds(minOf(60L, 1L shl minOf(row.attempts, 6)))
        db.sql("UPDATE outbox SET attempts = attempts + 1, next_attempt_at = ?, last_result = ? WHERE id = ?")
            .params(clock.instant().plus(backoff).ts(), why.take(200), row.id).update()
    }
}
