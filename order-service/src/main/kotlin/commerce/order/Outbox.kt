package commerce.order

import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.util.UUID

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
 * outbox 릴레이. 세 단계로 나눠 **HTTP를 보내는 동안 DB 커넥션을 쥐지 않습니다.**
 *   ① 집기: 짧은 트랜잭션에서 SKIP LOCKED로 행을 잡아 SENDING + 임대 토큰·기한을 적고 커밋
 *   ② 보내기: 커넥션 없이 쿠폰 서비스에 HTTP
 *   ③ 기록: 행마다 트랜잭션. 임대 토큰이 아직 내 것일 때만 결과와 주문 쪽 후속 처리(시도 종료·이행 보류)를 커밋
 * 측정(노트북): 예전 방식(HTTP 동안 트랜잭션)은 작업자를 늘리면 요청 경로의 커넥션 풀을 빼앗았습니다. load-test/README.md.
 * 보내다 죽은 작업자의 행은 임대 기한이 지나면 다시 집힙니다. 쿠폰 명령은 멱등이라 다시 보내도 같은 답입니다.
 */
@Component
class OutboxRelay(
    private val db: JdbcClient,
    private val clock: Clock,
    private val json: ObjectMapper,
    private val coupon: CouponClient,
    private val tx: TransactionTemplate,
    private val events: Events,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    private data class Row(
        val id: Long, val orderId: Long, val command: String, val usageId: String, val payload: String, val attempts: Int, val token: String,
    )

    /** @return 이번에 집은 행 수 */
    fun relayOnce(limit: Int = 20): Int {
        val rows = claim(limit)
        rows.forEach { row ->
            val res = try {
                send(row)
            } catch (e: CouponUnavailableException) {
                null
            } catch (e: Exception) {
                log.warn("outbox {} unexpected error, retry later", row.id, e)
                null
            }
            try {
                tx.execute { if (res == null) retry(row, "unavailable or error") else record(row, res) }
            } catch (e: Exception) {
                log.warn("outbox {} record failed, lease will expire and it will be resent", row.id, e)
            }
        }
        return rows.size
    }

    private fun claim(limit: Int): List<Row> = tx.execute {
        val now = clock.instant()
        val token = UUID.randomUUID().toString()
        // 상태별로 나눠 ix_status_id만 타게 합니다(V4, OR 하나면 PK를 처음부터 훑음).
        fun pick(cond: String, n: Int) = db.sql("SELECT id FROM outbox WHERE $cond ORDER BY id LIMIT ? FOR UPDATE SKIP LOCKED")
            .params(now.ts(), n).query(Long::class.java).list()
        val expired = pick("status = 'SENDING' AND lease_until <= ?", limit)
        val ids = expired + pick("status = 'PENDING' AND next_attempt_at <= ?", limit - expired.size)
        if (ids.isEmpty()) return@execute emptyList()
        db.sql("UPDATE outbox SET status = 'SENDING', lease_token = :t, lease_until = :u WHERE id IN (:ids)")
            .param("t", token).param("u", now.plus(LEASE).ts()).param("ids", ids).update()
        db.sql("SELECT id, order_id, command, usage_id, payload, attempts FROM outbox WHERE id IN (:ids) ORDER BY id")
            .param("ids", ids).query { rs, _ ->
                Row(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getInt(6), token)
            }.list()
    }!!

    @Suppress("UNCHECKED_CAST")
    private fun send(row: Row): CouponResponse =
        coupon.post("/internal/usages/${row.usageId}/${row.command}", json.readValue(row.payload, Map::class.java) as Map<String, Any?>)

    /** 임대가 아직 내 것일 때만 반영합니다. 기한이 지나 다른 작업자가 집어 갔다면 그쪽 결과가 기준입니다. */
    private fun record(row: Row, res: CouponResponse) {
        when {
            res.ok -> {
                if (!finish(row, "DONE", res)) return
                when (row.command) {
                    "release" -> db.sql("UPDATE payment_attempts SET status = 'CLOSED', updated_at = ? WHERE usage_id = ? AND status = 'RELEASING'")
                        .params(clock.instant().ts(), row.usageId).update()
                    "restore" -> {
                        db.sql("UPDATE orders SET coupon_result = ? WHERE id = ?").params(res.body["result"], row.orderId).update()
                        if (res.body["result"] == "COMPENSATED") {
                            events.record(row.orderId, "COUPON_COMPENSATED",
                                mapOf("couponId" to res.body["compensationCouponId"], "expiresAt" to res.body["expiresAt"]))
                        }
                    }
                }
            }
            // 425: 확정 결과가 아직 없음(51 §3-4). 5xx: 일시 장애. 둘 다 같은 내용으로 나중에 다시 보냅니다.
            res.status == 425 || res.status >= 500 -> retry(row, "${res.status} ${res.body["code"]}")
            row.command == "confirm" && res.status == 422 -> {
                // 51 §4-3: 승인은 됐는데 쿠폰 확정이 거절됨 = 주문 서비스 버그 신호. 이행을 멈추고 승인 취소로 넘깁니다.
                if (!finish(row, "FAILED", res)) return
                db.sql("UPDATE orders SET status = 'HOLD' WHERE id = ? AND status = 'PAID'").param(row.orderId).update()
                log.error("ALERT confirm rejected order={} usage={} body={}", row.orderId, row.usageId, res.body)
            }
            else -> {
                if (!finish(row, "FAILED", res)) return
                // 해제가 거절되면 시도가 RELEASING에 갇힙니다. 사람이 볼 종단 상태로 옮겨 "왜 결제가 안 되나"가 보이게 합니다.
                if (row.command == "release") {
                    db.sql("UPDATE payment_attempts SET status = 'MANUAL_REVIEW', updated_at = ? WHERE usage_id = ? AND status = 'RELEASING'")
                        .params(clock.instant().ts(), row.usageId).update()
                }
                log.error("ALERT outbox {} failed order={} usage={} {} {}", row.command, row.orderId, row.usageId, res.status, res.body)
            }
        }
    }

    private fun finish(row: Row, status: String, res: CouponResponse): Boolean =
        db.sql("UPDATE outbox SET status = ?, attempts = attempts + 1, last_result = ?, lease_token = NULL WHERE id = ? AND lease_token = ?")
            .params(status, "${res.status} ${res.body}".take(200), row.id, row.token).update() == 1

    private fun retry(row: Row, why: String) {
        val backoff = Duration.ofSeconds(minOf(60L, 1L shl minOf(row.attempts, 6)))
        db.sql(
            """UPDATE outbox SET status = 'PENDING', attempts = attempts + 1, next_attempt_at = ?, last_result = ?, lease_token = NULL
               WHERE id = ? AND lease_token = ?""",
        ).params(clock.instant().plus(backoff).ts(), why.take(200), row.id, row.token).update()
    }

    companion object {
        /** 임대 기한: 쿠폰 HTTP 읽기 타임아웃(3초)보다 충분히 길게 */
        val LEASE: Duration = Duration.ofSeconds(30)
    }
}
