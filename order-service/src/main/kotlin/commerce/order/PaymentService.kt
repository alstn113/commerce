package commerce.order

import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.util.UUID

data class PayResult(val status: Int, val code: String, val attemptId: String?, val amount: Long? = null)

/**
 * 결제 사가(토스페이먼츠 기준). 주문 서비스가 이끌고, 쿠폰을 푸는 결정도 여기서만 내립니다(51 결론 1).
 *
 * 1) prepare : 시도 생성(RESERVING) → 쿠폰 reserve(최종 금액으로 검증, 할인 고정) → READY, 결제창에 넣을 금액 반환
 * 2) 사용자  : 토스 결제창에서 인증 → successUrl로 paymentKey, orderId(=attemptId), amount
 * 3) confirm : 금액 대조(변조 방지) → PENDING→PAYING 조건부 전이 → 토스 confirm → PAID + outbox(confirm)
 *
 * 실패 갈래: 쿠폰 거절 → 시도 닫음 / 쿠폰 불명 → release / 이미 만료 → release(배치) /
 *           카드 거절 → PENDING + release / 승인 불명 → UNKNOWN(예약 유지) → reconcile
 */
@Service
class PaymentService(
    private val db: JdbcClient,
    private val clock: Clock,
    private val props: CommerceProps,
    private val coupon: CouponClient,
    private val pg: PaymentGateway,
    private val outbox: Outbox,
    private val orders: OrderService,
    private val tx: TransactionTemplate,
    private val events: Events,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun prepare(orderId: Long, userId: Long, userCouponId: Long?): PayResult {
        val a = openAttempt(orderId, userId, userCouponId)
        if (a.status == "READY") return PayResult(200, "READY", a.id, a.amount) // 결제창을 닫았다 다시 연 경우: 같은 시도
        var discount = 0L
        if (userCouponId != null) {
            val res = try {
                coupon.reserve(userCouponId, orderId, a.id, userId, a.total)
            } catch (e: CouponUnavailableException) {
                null
            }
            if (res == null || res.status >= 500) {
                // 예약됐는지 모름. 결제는 진행하지 않고(51 §6 마지막 행) 같은 usageId로 해제를 보냅니다.
                tx.execute { orders.releaseAttempt(orderId, a.id, a.usageId, "RESERVING", "PAYMENT_FAILED") }
                return PayResult(503, "COUPON_UNAVAILABLE", a.id)
            }
            if (!res.ok) {
                tx.execute { orders.releaseAttempt(orderId, a.id, null, "RESERVING", "-") } // 예약 안 됨 → 그냥 닫음
                return PayResult(res.status, res.body["code"].toString(), a.id)
            }
            discount = (res.body["discountAmount"] as Number).toLong()
        }
        val amount = a.total - discount
        val n = db.sql("UPDATE payment_attempts SET status = 'READY', discount = ?, amount = ?, updated_at = ? WHERE id = ? AND status = 'RESERVING'")
            .params(discount, amount, clock.instant().ts(), a.id).update()
        if (n == 0) return PayResult(409, "ORDER_EXPIRED", a.id) // 그 사이 만료 배치가 시도를 RELEASING으로 가져감
        return PayResult(200, "READY", a.id, amount)
    }

    /** 결제창 이탈: READY 시도를 닫고 쿠폰을 풉니다. 해제가 확인되면 새 시도를 열 수 있습니다. */
    fun abandon(orderId: Long, userId: Long, attemptId: String) {
        tx.execute {
            val usageId = db.sql(
                "SELECT a.usage_id FROM payment_attempts a JOIN orders o ON o.id = a.order_id WHERE a.id = ? AND a.order_id = ? AND o.user_id = ?",
            ).params(attemptId, orderId, userId).query { rs, _ -> rs.getString(1) }.optional()
                .orElseThrow { ApiException(404, "ATTEMPT_NOT_FOUND") }
            orders.releaseAttempt(orderId, attemptId, usageId, "READY", "PAYMENT_FAILED")
        }
    }

    fun confirm(orderId: Long, userId: Long, attemptId: String, paymentKey: String, amount: Long): PayResult {
        val start = startPaying(orderId, userId, attemptId, paymentKey, amount)
        if (start != null) return start
        return callConfirm(attemptId, paymentKey, amount)
    }

    /** PAYING/UNKNOWN에 오래 머문 시도를 같은 orderId(=attemptId)로 토스에 대조합니다(51 §4-2). */
    fun reconcile(): Int {
        val now = clock.instant()
        val stuck = db.sql(
            "SELECT id, payment_key, amount, created_at FROM payment_attempts WHERE status IN ('PAYING', 'UNKNOWN') AND updated_at <= ?",
        ).param(now.minus(props.reconcileAfter).ts()).query { rs, _ ->
            Stuck(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getTimestamp(4).toInstant())
        }.list()
        stuck.forEach { s -> runCatching { reconcileOne(s, now) }.onFailure { log.warn("reconcile {} failed, next round", s.id, it) } }
        return stuck.size
    }

    private fun reconcileOne(s: Stuck, now: java.time.Instant) {
        // 토스에 orderId(=attemptId)로 묻습니다. DONE이면 승인, ABORTED·EXPIRED면 최종 실패.
        // 아직 승인 전(READY·IN_PROGRESS·없음)이면 같은 멱등키로 승인을 다시 보냅니다: 이미 처리됐으면 첫 응답이 오고, 10분이 지났으면 EXPIRED로 끝납니다.
        val r = try {
            TossCodes.ofStatus(pg.getByOrderId(s.id)?.status) ?: classify { pg.confirm(s.paymentKey, s.id, s.amount, s.id) }
        } catch (e: Exception) {
            PgResult.UNKNOWN // 조회조차 안 됨(토스 장애·네트워크)
        }
        if (r == PgResult.UNKNOWN) {
            if (!s.createdAt.isAfter(now.minus(props.manualReviewAfter))) {
                db.sql("UPDATE payment_attempts SET status = 'MANUAL_REVIEW', updated_at = ? WHERE id = ? AND status IN ('PAYING','UNKNOWN')")
                    .params(now.ts(), s.id).update()
                log.error("ALERT attempt {} unresolved, handed to manual review (coupon stays RESERVED)", s.id)
            }
            return
        }
        apply(s.id, r)
    }

    /**
     * 웹훅 PAYMENT_STATUS_CHANGED. 본문은 믿지 않고 orderId만 꺼내 조회 API로 다시 확인합니다(토스 웹훅 가이드 권장).
     * 같은 웹훅이 여러 번 와도(최대 7회 재전송) apply가 시도 상태로 한 번만 반영합니다.
     */
    fun onWebhook(orderId: String) {
        val r = TossCodes.ofStatus(pg.getByOrderId(orderId)?.status) ?: return
        val exists = db.sql("SELECT COUNT(*) FROM payment_attempts WHERE id = ?").param(orderId).query(Int::class.java).single() > 0
        if (exists) apply(orderId, r)
    }

    /** 토스 승인 호출 결과를 세 갈래로. 문서 59 §6 매핑. */
    private fun classify(call: () -> TossPayment): PgResult = try {
        TossCodes.ofStatus(call().status) ?: PgResult.UNKNOWN
    } catch (e: TossApiException) {
        if (e.code in TossCodes.FINAL_FAILURE) PgResult.DECLINED
        else PgResult.UNKNOWN.also { log.warn("toss confirm {} → treat as unknown", e.message) } // ALREADY_PROCESSED·PROCESSING·PROVIDER_ERROR·5xx
    } catch (e: PgTimeoutException) {
        PgResult.UNKNOWN
    }

    /** 확정이 거절돼 이행을 멈춘 주문(HOLD): 승인 취소 → CANCELED + release(APPROVAL_CANCELED). 51 §4-3. */
    fun cancelHeld(): Int {
        val ids = db.sql("SELECT id FROM orders WHERE status = 'HOLD'").query(Long::class.java).list()
        ids.forEach { id -> runCatching { cancelHeldOne(id) }.onFailure { log.error("ALERT hold cancel failed order={}", id, it) } }
        return ids.size
    }

    private fun cancelHeldOne(id: Long) {
            tx.execute {
                // 확정 재시도 중에 일부 수량이 이미 취소됐을 수 있으니, 남은 실결제액만 취소합니다.
                val o = db.sql(
                    """SELECT a.id, a.payment_key, a.usage_id,
                         (SELECT COALESCE(SUM(u.paid), 0) FROM order_units u WHERE u.order_id = o.id AND u.canceled_at IS NULL)
                       FROM orders o JOIN payment_attempts a ON a.id = o.active_attempt_id
                       WHERE o.id = ? AND o.status = 'HOLD' FOR UPDATE OF o""",
                ).param(id).query { rs, _ -> listOf(rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4)) }
                    .optional().orElse(null) ?: return@execute
                val attemptId = o[0] as String
                if (o[3] as Long > 0) pg.cancel(o[1] as String, "쿠폰 확정 실패로 주문 취소", o[3] as Long, "hold:$attemptId") // 같은 키면 토스가 한 번만 취소
                val now = clock.instant()
                orders.restockAll(id)
                db.sql("UPDATE order_units SET canceled_at = ? WHERE order_id = ? AND canceled_at IS NULL").params(now.ts(), id).update()
                db.sql("UPDATE orders SET status = 'CANCELED', cancel_completed_at = ? WHERE id = ?").params(now.ts(), id).update()
                orders.releaseAttempt(id, attemptId, o[2] as String?, "APPROVED", "APPROVAL_CANCELED")
                events.record(id, "ORDER_CANCELED", mapOf("refundAmount" to o[3], "reason" to "COUPON_CONFIRM_REJECTED"))
            }
    }

    // ---- 단계 ----

    private data class Attempt(val id: String, val status: String, val total: Long, val usageId: String?, val amount: Long?)
    private data class Stuck(val id: String, val paymentKey: String, val amount: Long, val createdAt: java.time.Instant)

    /**
     * 주문 행을 잠그고 "닫히지 않은 시도가 없을 때만" 새 시도를 엽니다(51 §2: 한 주문에 활성 시도 하나).
     * 같은 쿠폰의 READY 시도가 있으면 그것을 돌려줍니다(결제창 재진입).
     */
    private fun openAttempt(orderId: Long, userId: Long, userCouponId: Long?): Attempt = tx.execute {
        val o = db.sql("SELECT status, total_amount, pay_deadline FROM orders WHERE id = ? AND user_id = ? FOR UPDATE")
            .params(orderId, userId).query { rs, _ -> Triple(rs.getString(1), rs.getLong(2), rs.getTimestamp(3).toInstant()) }
            .optional().orElseThrow { ApiException(404, "ORDER_NOT_FOUND") }
        val now = clock.instant()
        if (o.first != "PENDING") throw ApiException(409, "ORDER_NOT_PAYABLE")
        if (!o.third.isAfter(now)) throw ApiException(409, "ORDER_EXPIRED")
        val open = db.sql("SELECT id, status, user_coupon_id, usage_id, amount FROM payment_attempts WHERE order_id = ? AND status <> 'CLOSED'")
            .param(orderId).query { rs, _ ->
                Pair(Attempt(rs.getString(1), rs.getString(2), o.second, rs.getString(4), rs.getObject(5)?.let { (it as Number).toLong() }),
                    rs.getObject(3)?.let { (it as Number).toLong() })
            }.list()
        open.firstOrNull()?.let { (a, coupon) ->
            if (a.status == "READY" && coupon == userCouponId) return@execute a
            throw ApiException(409, "ATTEMPT_IN_PROGRESS")
        }
        val id = UUID.randomUUID().toString()
        val usageId = userCouponId?.let { "${id}_$it" } // 쿠폰 서비스와 같은 규칙(결정적)
        db.sql(
            """INSERT INTO payment_attempts(id, order_id, status, user_coupon_id, usage_id, created_at, updated_at)
               VALUES (?, ?, 'RESERVING', ?, ?, ?, ?)""",
        ).params(id, orderId, userCouponId, usageId, now.ts(), now.ts()).update()
        Attempt(id, "RESERVING", o.second, usageId, null)
    }!!

    /**
     * 51 §4-2의 핵심: PENDING → PAYING 조건부 전이. 만료 배치와 둘 중 하나만 성공합니다.
     * 전이에 성공한 시도만 토스 confirm을 부릅니다. 할인 안분도 여기서 고정합니다.
     * @return null이면 진행, 아니면 실패 응답
     */
    private fun startPaying(orderId: Long, userId: Long, attemptId: String, paymentKey: String, amount: Long): PayResult? = tx.execute {
        // 잠금 순서는 어디서나 orders → payment_attempts (만료 배치·취소와 같게. 반대면 마감 직전 confirm과 배치가 교착)
        db.sql("SELECT id FROM orders WHERE id = ? AND user_id = ? FOR UPDATE").params(orderId, userId).query(Long::class.java)
            .optional().orElseThrow { ApiException(404, "ATTEMPT_NOT_FOUND") }
        val a = db.sql(
            """SELECT a.status, a.amount, a.discount FROM payment_attempts a JOIN orders o ON o.id = a.order_id
               WHERE a.id = ? AND a.order_id = ? AND o.user_id = ? FOR UPDATE""",
        ).params(attemptId, orderId, userId).query { rs, _ -> Triple(rs.getString(1), rs.getLong(2), rs.getLong(3)) }
            .optional().orElseThrow { ApiException(404, "ATTEMPT_NOT_FOUND") }
        if (a.first != "READY") return@execute PayResult(409, "ATTEMPT_NOT_READY", attemptId)
        // 토스 가이드: successUrl의 amount는 클라이언트가 바꿀 수 있으므로 서버가 저장한 금액과 대조합니다.
        if (a.second != amount) return@execute PayResult(400, "AMOUNT_TAMPERED", attemptId)
        val now = clock.instant()
        val n = db.sql(
            """UPDATE orders SET status = 'PAYING', active_attempt_id = ?, discount_amount = ?, paid_amount = total_amount - ?
               WHERE id = ? AND status = 'PENDING' AND pay_deadline > ?""",
        ).params(attemptId, a.third, a.third, orderId, now.ts()).update()
        if (n == 0) return@execute PayResult(409, "ORDER_EXPIRED", attemptId) // 시도는 READY로 남고 만료 배치가 해제
        db.sql("UPDATE payment_attempts SET status = 'PAYING', payment_key = ?, updated_at = ? WHERE id = ?")
            .params(paymentKey, now.ts(), attemptId).update()
        val units = db.sql("SELECT id, unit_price FROM order_units WHERE order_id = ? ORDER BY id")
            .param(orderId).query { rs, _ -> rs.getLong(1) to rs.getLong(2) }.list()
        DiscountAllocator.allocate(units.map { it.second }, a.third).forEachIndexed { i, d ->
            db.sql("UPDATE order_units SET discount = ?, paid = unit_price - ? WHERE id = ?").params(d, d, units[i].first).update()
        }
        null
    }

    private fun callConfirm(attemptId: String, paymentKey: String, amount: Long): PayResult {
        val r = classify { pg.confirm(paymentKey, attemptId, amount, idempotencyKey = attemptId) }
        if (r == PgResult.UNKNOWN) {
            // 승인됐는지 모름. 쿠폰 예약은 그대로 두고(풀면 "할인 없이 승인된 주문"이 생길 수 있음) 대조로 넘깁니다.
            db.sql("UPDATE payment_attempts SET status = 'UNKNOWN', updated_at = ? WHERE id = ? AND status = 'PAYING'")
                .params(clock.instant().ts(), attemptId).update()
            return PayResult(202, "PAYMENT_UNKNOWN", attemptId)
        }
        apply(attemptId, r)
        return if (r == PgResult.APPROVED) PayResult(200, "PAID", attemptId, amount) else PayResult(402, "CARD_DECLINED", attemptId)
    }

    /** PG 결론을 주문에 반영합니다. 요청 스레드와 대조 배치가 동시에 와도 시도 행 잠금으로 한 번만 반영됩니다. */
    private fun apply(attemptId: String, r: PgResult) {
        if (r == PgResult.UNKNOWN) return
        tx.execute {
            val owner = db.sql("SELECT order_id FROM payment_attempts WHERE id = ?").param(attemptId).query(Long::class.java).single()
            db.sql("SELECT id FROM orders WHERE id = ? FOR UPDATE").param(owner).query(Long::class.java).single() // orders 먼저
            val a = db.sql("SELECT order_id, status, usage_id, discount FROM payment_attempts WHERE id = ? FOR UPDATE")
                .param(attemptId).query { rs, _ -> listOf(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getLong(4)) }.single()
            val orderId = a[0] as Long
            val from = a[1] as String
            val usageId = a[2] as String?
            if (from !in setOf("PAYING", "UNKNOWN", "MANUAL_REVIEW")) return@execute
            val now = clock.instant().ts()
            if (r == PgResult.APPROVED) {
                db.sql("UPDATE payment_attempts SET status = 'APPROVED', updated_at = ? WHERE id = ?").params(now, attemptId).update()
                val n = db.sql("UPDATE orders SET status = 'PAID' WHERE id = ? AND status = 'PAYING' AND active_attempt_id = ?")
                    .params(orderId, attemptId).update()
                check(n == 1)
                if (usageId != null) outbox.enqueue(orderId, "confirm", usageId, mapOf("discountAmount" to a[3], "seq" to 2))
                val paid = db.sql("SELECT paid_amount FROM orders WHERE id = ?").param(orderId).query(Long::class.java).single()
                events.record(orderId, "ORDER_PAID", mapOf("paidAmount" to paid, "discountAmount" to a[3]))
            } else {
                // 거절: 주문은 다시 결제 가능(PENDING), 쿠폰은 해제. 다른 카드로 재결제하면 새 시도·새 사용 건입니다.
                val back = db.sql(
                    """UPDATE orders SET status = 'PENDING', active_attempt_id = NULL, discount_amount = 0, paid_amount = total_amount
                       WHERE id = ? AND status = 'PAYING' AND active_attempt_id = ?""",
                ).params(orderId, attemptId).update()
                db.sql("UPDATE order_units SET discount = 0, paid = unit_price WHERE order_id = ?").param(orderId).update()
                orders.releaseAttempt(orderId, attemptId, usageId, from, "PAYMENT_FAILED")
                if (back == 1) events.record(orderId, "PAYMENT_FAILED")
            }
        }
    }
}
