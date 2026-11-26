package commerce.coupon

import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.time.Instant

data class ReserveRequest(val orderId: Long, val paymentAttemptId: String, val userId: Long, val finalOrderAmount: Long)
data class ConfirmRequest(val discountAmount: Long, val seq: Int)
data class ReleaseRequest(val reason: String, val seq: Int)
data class RestoreRequest(val cancelCompletedAt: Instant, val fault: String, val seq: Int)

private data class Usage(val usageId: String, val attemptId: String, val userCouponId: Long, val status: String, val discount: Long?)

private val CLOSED = setOf("RELEASED", "RESTORED", "NOT_RESTORED", "COMPENSATED")
private val RELEASE_REASONS = setOf("EXPIRED_UNPAID", "PAYMENT_FAILED", "APPROVAL_CANCELED")
const val COMPENSATION_DAYS = 7L

fun usageIdOf(paymentAttemptId: String, userCouponId: Long) = "${paymentAttemptId}_$userCouponId"

/**
 * 51 §3 처리 규칙. 모든 명령은 한 트랜잭션에서
 * ① 사용 건 잠금 → ② 같은 순번 기록이 있으면 지문 비교(저장된 응답 / 422) → ③ 쿠폰 행 조건부 UPDATE + 사용 건 + 명령 기록 커밋.
 */
@Service
class UsageService(
    private val db: JdbcClient,
    private val clock: Clock,
    private val issue: IssueService,
    private val json: ObjectMapper,
) {

    @Transactional
    fun reserve(userCouponId: Long, req: ReserveRequest): Result {
        val usageId = usageIdOf(req.paymentAttemptId, userCouponId)
        val hash = hash("reserve", userCouponId, req.orderId, req.paymentAttemptId, req.userId, req.finalOrderAmount)
        lockUsage(usageId)?.let { return replayReserve(it, hash) }

        val now = clock.instant()
        val c = db.sql(
            """SELECT c.user_id, c.expires_at, t.discount_type, t.discount_value, t.min_order_amount, t.max_discount
               FROM user_coupons c JOIN coupon_templates t ON t.id = c.template_id WHERE c.id = ?""",
        ).param(userCouponId).query { rs, _ ->
            CouponView(rs.getLong(1), rs.getTimestamp(2).toInstant(), rs.getString(3), rs.getLong(4), rs.getLong(5), rs.getObject(6)?.let { (it as Number).toLong() })
        }.optional().orElse(null)
        if (c == null || c.userId != req.userId) return Result.error(404, "COUPON_NOT_FOUND")
        // 51 §4-1: 조건은 승인 전에 최종 금액으로 한 번에 검증하고, 할인액은 여기서 고정합니다.
        if (req.finalOrderAmount < c.minOrderAmount) return Result.error(422, "MIN_ORDER_AMOUNT_NOT_MET")
        val discount = c.discountFor(req.finalOrderAmount)

        val updated = db.sql(
            """UPDATE user_coupons SET status = 'RESERVED', holder_attempt_id = ?
               WHERE id = ? AND user_id = ? AND status = 'ISSUED' AND expires_at > ?""",
        ).params(req.paymentAttemptId, userCouponId, req.userId, now.ts()).update()
        if (updated == 0) {
            // 0행: 같은 예약이 동시에 들어와 먼저 커밋됐을 수 있으니 사용 건부터 다시 봅니다.
            // 잠금 순서는 다른 명령과 같게 "사용 건 → 쿠폰"(반대로 잡으면 release와 데드락). 이유 판정은 잠금 없는 읽기로 충분합니다.
            lockUsage(usageId)?.let { return replayReserve(it, hash) }
            val cur = db.sql("SELECT status, holder_attempt_id FROM user_coupons WHERE id = ?")
                .param(userCouponId).query { rs, _ -> rs.getString(1) to rs.getString(2) }.single()
            return if (cur.first == "ISSUED") Result.error(422, "COUPON_EXPIRED")
            else Result.error(409, "COUPON_HELD", "holderAttemptId" to cur.second)
        }
        db.sql(
            """INSERT INTO coupon_usages(usage_id, order_id, payment_attempt_id, user_coupon_id, status, discount_amount, updated_at)
               VALUES (?, ?, ?, ?, 'RESERVED', ?, ?)""",
        ).params(usageId, req.orderId, req.paymentAttemptId, userCouponId, discount, now.ts()).update()
        return record(usageId, 1, "reserve", hash, Result.ok("usageId" to usageId, "discountAmount" to discount))
    }

    @Transactional
    fun confirm(usageId: String, req: ConfirmRequest): Result {
        if (req.seq != 2) return Result.error(400, "BAD_SEQ")
        val hash = hash("confirm", usageId, req.discountAmount)
        val u = lockUsage(usageId) ?: return Result.error(404, "USAGE_NOT_FOUND")
        replay(usageId, 2, hash)?.let { return it }
        if (u.status != "RESERVED") return Result.error(409, "NO_RESERVATION", "usageStatus" to u.status)
        if (req.discountAmount != u.discount) {
            // 주문 서비스 버그 신호. 완료 결과로 저장해 재전송에도 같은 422를 줍니다.
            setUsage(usageId, "CONFIRM_REJECTED")
            return record(usageId, 2, "confirm", hash, Result.error(422, "AMOUNT_MISMATCH", "reservedDiscount" to u.discount))
        }
        moveCoupon(u, from = "RESERVED", to = "USED")
        setUsage(usageId, "CONFIRMED")
        return record(usageId, 2, "confirm", hash, Result.ok("status" to "CONFIRMED"))
    }

    @Transactional
    fun release(usageId: String, req: ReleaseRequest): Result {
        if (req.seq != 3) return Result.error(400, "BAD_SEQ")
        if (req.reason !in RELEASE_REASONS) return Result.error(400, "BAD_REASON")
        val hash = hash("release", usageId, req.reason)
        val u = lockUsage(usageId) ?: return tombstone(usageId, hash)
        replay(usageId, 3, hash)?.let { return it }
        return when (u.status) {
            "RESERVED", "CONFIRM_REJECTED" -> releaseNow(u, hash, "release")
            "CONFIRMED" -> Result.error(409, "ALREADY_CONFIRMED") // 확정 뒤는 해제가 아니라 복원
            else -> Result.error(409, "USAGE_CLOSED", "usageStatus" to u.status)
        }
    }

    @Transactional
    fun restore(usageId: String, req: RestoreRequest): Result {
        if (req.seq != 3) return Result.error(400, "BAD_SEQ")
        if (req.fault !in setOf("CUSTOMER", "SELLER")) return Result.error(400, "BAD_FAULT")
        val hash = hash("restore", usageId, req.cancelCompletedAt, req.fault)
        val u = lockUsage(usageId) ?: return Result.error(404, "USAGE_NOT_FOUND")
        replay(usageId, 3, hash)?.let { return it }
        return when (u.status) {
            // 확정 결과가 아직 없음: 저장하지 않고 순번도 쓰지 않습니다. 보내는 쪽이 나중에 다시 보냅니다.
            "RESERVED" -> Result.error(425, "CONFIRM_PENDING")
            // 확정이 영구 거절됐던 건은 만료·귀책 판정 없이 해제로 끝냅니다.
            "CONFIRM_REJECTED" -> releaseNow(u, hash, "restore")
            "CONFIRMED" -> restoreConfirmed(u, req, hash)
            else -> Result.error(409, "USAGE_CLOSED", "usageStatus" to u.status)
        }
    }

    fun find(usageId: String?, paymentAttemptId: String?): Result {
        val rows = db.sql(
            "SELECT usage_id, status, discount_amount FROM coupon_usages WHERE usage_id = ? OR payment_attempt_id = ?",
        ).params(usageId, paymentAttemptId).query { rs, _ ->
            mapOf("usageId" to rs.getString(1), "status" to rs.getString(2), "discountAmount" to rs.getObject(3))
        }.list()
        if (rows.isEmpty()) return Result.error(404, "USAGE_NOT_FOUND")
        val withCommands = rows.map { u ->
            u + ("commands" to db.sql("SELECT seq, command, response_status FROM coupon_usage_commands WHERE usage_id = ? ORDER BY seq")
                .param(u["usageId"]).query { rs, _ -> mapOf("seq" to rs.getInt(1), "command" to rs.getString(2), "status" to rs.getInt(3)) }.list())
        }
        return Result.ok("usages" to withCommands)
    }

    // ---- 내부 ----

    private fun restoreConfirmed(u: Usage, req: RestoreRequest, hash: String): Result {
        val c = db.sql("SELECT user_id, template_id, expires_at FROM user_coupons WHERE id = ? FOR UPDATE")
            .param(u.userCouponId).query { rs, _ -> Triple(rs.getLong(1), rs.getLong(2), rs.getTimestamp(3).toInstant()) }.single()
        // 51 §4-4: 도착 시각이 아니라 취소 완료 시각에 유효했는지로 판정합니다.
        if (c.third.isAfter(req.cancelCompletedAt)) {
            moveCoupon(u, from = "USED", to = "ISSUED")
            setUsage(u.usageId, "RESTORED")
            return record(u.usageId, 3, "restore", hash, Result.ok("result" to "RESTORED"))
        }
        if (req.fault == "CUSTOMER") {
            setUsage(u.usageId, "NOT_RESTORED")
            return record(u.usageId, 3, "restore", hash, Result.ok("result" to "NOT_RESTORED"))
        }
        // 판매자 귀책 + 만료: 원래 쿠폰을 되살리지 않고 보상 쿠폰 한 장. UNIQUE(source_usage_id)로 원 사용 건당 한 장.
        val now = clock.instant()
        val expiresAt = now.plus(Duration.ofDays(COMPENSATION_DAYS))
        val id = issue.insertCoupon(c.first, c.second, expiresAt, "COMPENSATION", null, u.usageId, now)
        setUsage(u.usageId, "COMPENSATED")
        return record(
            u.usageId, 3, "restore", hash,
            Result.ok("result" to "COMPENSATED", "compensationCouponId" to id, "expiresAt" to expiresAt.toString()),
        )
    }

    private fun releaseNow(u: Usage, hash: String, command: String): Result {
        moveCoupon(u, from = "RESERVED", to = "ISSUED")
        setUsage(u.usageId, "RELEASED")
        return record(u.usageId, 3, command, hash, Result.ok("result" to "RELEASED"))
    }

    /**
     * 예약 없이 해제가 먼저 왔습니다(주문 서비스가 예약 응답을 못 받았거나, 예약 요청이 아직 길 위에 있음).
     * 종료된 사용 건을 남겨 두면, 늦게 도착한 같은 시도의 예약은 409로 막히고 쿠폰을 다시 잠그지 않습니다.
     */
    private fun tombstone(usageId: String, hash: String): Result {
        val attemptId = usageId.substringBeforeLast('_')
        val couponId = usageId.substringAfterLast('_').toLongOrNull() ?: return Result.error(400, "BAD_USAGE_ID")
        // "a_01"처럼 규칙과 다른 표기로 묘비를 만들면 늦은 reserve("a_1")가 묘비를 못 찾습니다.
        if (usageIdOf(attemptId, couponId) != usageId) return Result.error(400, "BAD_USAGE_ID")
        db.sql(
            """INSERT INTO coupon_usages(usage_id, payment_attempt_id, user_coupon_id, status, updated_at)
               VALUES (?, ?, ?, 'RELEASED', ?)""",
        ).params(usageId, attemptId, couponId, clock.instant().ts()).update()
        return record(usageId, 3, "release", hash, Result.ok("result" to "RELEASED", "tombstone" to true))
    }

    private fun replayReserve(u: Usage, hash: String): Result {
        // 51 §3-3: 종료된 사용 건의 늦은 예약은 저장된 응답보다 409가 우선입니다.
        if (u.status in CLOSED) return Result.error(409, "USAGE_CLOSED", "usageStatus" to u.status)
        return replay(u.usageId, 1, hash) ?: Result.error(409, "USAGE_CLOSED", "usageStatus" to u.status)
    }

    private fun replay(usageId: String, seq: Int, hash: String): Result? =
        db.sql("SELECT request_hash, response_status, response_body FROM coupon_usage_commands WHERE usage_id = ? AND seq = ?")
            .params(usageId, seq).query { rs, _ ->
                if (rs.getString(1) != hash) Result.error(422, "IDEMPOTENCY_MISMATCH")
                else Result(rs.getInt(2), json.readValue(rs.getString(3), Map::class.java) as Map<String, Any?> + ("replayed" to true))
            }.optional().orElse(null)

    private fun record(usageId: String, seq: Int, command: String, hash: String, result: Result): Result {
        db.sql(
            """INSERT INTO coupon_usage_commands(usage_id, seq, command, request_hash, response_status, response_body, created_at)
               VALUES (?, ?, ?, ?, ?, ?, ?)""",
        ).params(usageId, seq, command, hash, result.status, json.writeValueAsString(result.body), clock.instant().ts()).update()
        return result
    }

    private fun lockUsage(usageId: String): Usage? =
        db.sql("SELECT usage_id, payment_attempt_id, user_coupon_id, status, discount_amount FROM coupon_usages WHERE usage_id = ? FOR UPDATE")
            .param(usageId).query { rs, _ ->
                Usage(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getString(4), rs.getObject(5)?.let { (it as Number).toLong() })
            }.optional().orElse(null)

    private fun setUsage(usageId: String, status: String) {
        db.sql("UPDATE coupon_usages SET status = ?, updated_at = ? WHERE usage_id = ?")
            .params(status, clock.instant().ts(), usageId).update()
    }

    /** 쿠폰 행은 "이 시도가 쥐고 있을 때만" 움직입니다. 0행이면 불변식이 깨진 것이라 롤백합니다. */
    private fun moveCoupon(u: Usage, from: String, to: String) {
        val holder = if (to == "ISSUED") null else u.attemptId
        val n = db.sql(
            "UPDATE user_coupons SET status = ?, holder_attempt_id = ? WHERE id = ? AND status = ? AND holder_attempt_id = ?",
        ).params(to, holder, u.userCouponId, from, u.attemptId).update()
        check(n == 1) { "coupon ${u.userCouponId} is not $from held by ${u.attemptId}" }
    }

    private fun hash(vararg parts: Any?): String =
        MessageDigest.getInstance("SHA-256").digest(parts.joinToString("|").toByteArray())
            .joinToString("") { "%02x".format(it) }
}

private data class CouponView(
    val userId: Long, val expiresAt: Instant, val type: String, val value: Long, val minOrderAmount: Long, val maxDiscount: Long?,
) {
    fun discountFor(amount: Long): Long =
        if (type == "FIXED") minOf(value, amount) else minOf(amount * value / 100, maxDiscount ?: Long.MAX_VALUE)
}
