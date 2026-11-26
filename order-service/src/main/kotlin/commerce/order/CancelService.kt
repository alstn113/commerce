package commerce.order

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/**
 * 취소. 부분 취소는 고른 수량에 저장된 실결제액만 환불하고 쿠폰은 건드리지 않습니다.
 * 마지막 수량까지 취소된 순간 = cancelCompletedAt, 그때 restore를 한 번 보냅니다(51 §5). 한 번에 전체 취소한 것과 결과가 같습니다.
 */
@Service
class CancelService(
    private val db: JdbcClient,
    private val clock: Clock,
    private val pg: PaymentGateway,
    private val outbox: Outbox,
    private val events: Events,
) {
    /** @param quantities itemId → 취소 수량. null이면 남은 전체. @return 환불액 */
    @Transactional
    fun cancel(orderId: Long, userId: Long, quantities: Map<Long, Int>?, fault: String): Long {
        require(fault in setOf("CUSTOMER", "SELLER"))
        // 주문 행 잠금: 같은 주문의 취소 두 건이 같은 수량을 두 번 환불하지 못하게 한 줄로 세웁니다.
        val (attemptId, paymentKey) = db.sql(
            """SELECT a.id, a.payment_key FROM orders o JOIN payment_attempts a ON a.id = o.active_attempt_id
               WHERE o.id = ? AND o.user_id = ? AND o.status = 'PAID' FOR UPDATE OF o""",
        ).params(orderId, userId).query { rs, _ -> rs.getString(1) to rs.getString(2) }
            .optional().orElseThrow { ApiException(409, "ORDER_NOT_CANCELABLE") }
        val active = db.sql("SELECT id, item_id, product_id, paid FROM order_units WHERE order_id = ? AND canceled_at IS NULL ORDER BY id")
            .param(orderId).query { rs, _ -> Unit4(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4)) }.list()
        val chosen = quantities?.flatMap { (itemId, qty) ->
            val units = active.filter { it.itemId == itemId }
            if (qty <= 0 || units.size < qty) throw ApiException(400, "BAD_CANCEL_QUANTITY")
            units.takeLast(qty) // 뒤 수량부터 취소(어느 수량이든 저장된 실결제액을 환불하므로 결과는 같음)
        } ?: active
        if (chosen.isEmpty()) throw ApiException(400, "NOTHING_TO_CANCEL")

        val refund = chosen.sumOf { it.paid }
        // 취소 멱등키는 수량 하나마다 하나. 커밋이 실패한 뒤 다른 묶음으로 다시 취소해도 같은 수량은 한 번만 환불됩니다.
        // (묶음 키 "cancel:1"로 환불 → 롤백 → "cancel:1,2,3"으로 재취소하면 1번을 두 번 환불하게 됨)
        // shortcut: PG 취소를 트랜잭션 안에서 부름. 수량이 많은 주문이면 "취소 요청 행 → 커밋 → PG → 결과 기록"으로 나눕니다.
        chosen.filter { it.paid > 0 }.forEach { pg.cancel(paymentKey, if (fault == "SELLER") "판매자 사정" else "고객 요청", it.paid, "cancel:${it.id}") }

        val now = clock.instant()
        chosen.forEach { u ->
            db.sql("UPDATE order_units SET canceled_at = ? WHERE id = ?").params(now.ts(), u.id).update()
            db.sql("UPDATE products SET stock = stock + 1 WHERE id = ?").param(u.productId).update()
        }
        if (chosen.size == active.size) {
            db.sql("UPDATE orders SET status = 'CANCELED', cancel_completed_at = ?, cancel_fault = ? WHERE id = ?")
                .params(now.ts(), fault, orderId).update()
            val usageId = db.sql("SELECT usage_id FROM payment_attempts WHERE id = ?").param(attemptId).query(String::class.java).optional().orElse(null)
            db.sql("UPDATE payment_attempts SET status = 'CANCELED', updated_at = ? WHERE id = ?").params(now.ts(), attemptId).update()
            if (usageId != null) {
                outbox.enqueue(orderId, "restore", usageId, mapOf("cancelCompletedAt" to now.toString(), "fault" to fault, "seq" to 3))
            }
            events.record(orderId, "ORDER_CANCELED", mapOf("refundAmount" to refund, "reason" to fault))
        } else {
            events.record(orderId, "ORDER_PARTIALLY_CANCELED", mapOf("refundAmount" to refund, "canceledUnits" to chosen.size))
        }
        return refund
    }

    private data class Unit4(val id: Long, val itemId: Long, val productId: Long, val paid: Long)
}
