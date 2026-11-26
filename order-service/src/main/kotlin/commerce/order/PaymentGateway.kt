package commerce.order

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

/**
 * PG 포트. 토스페이먼츠 코어 API 모양을 그대로 따릅니다(2026-11-26 확인, 문서 59 §6).
 * - confirm      = POST /v1/payments/confirm {paymentKey, orderId, amount} + Idempotency-Key
 * - getByOrderId = GET  /v1/payments/orders/{orderId}   (없으면 null)
 * - cancel       = POST /v1/payments/{paymentKey}/cancel {cancelReason, cancelAmount} + Idempotency-Key
 * 토스 orderId는 결제마다 고유해야 하므로 우리 주문 ID가 아니라 paymentAttemptId를 넣습니다.
 * 출처: https://docs.tosspayments.com/reference , https://docs.tosspayments.com/reference/using-api/idempotency-key
 */
interface PaymentGateway {
    /** @throws TossApiException 토스가 오류로 답함 @throws PgTimeoutException 응답을 못 받음(결과 모름) */
    fun confirm(paymentKey: String, orderId: String, amount: Long, idempotencyKey: String): TossPayment
    fun getByOrderId(orderId: String): TossPayment?
    fun cancel(paymentKey: String, cancelReason: String, cancelAmount: Long, idempotencyKey: String): TossPayment
}

/** Payment 객체 중 쓰는 필드. status: READY, IN_PROGRESS, DONE, CANCELED, PARTIAL_CANCELED, ABORTED, EXPIRED */
data class TossPayment(val paymentKey: String, val orderId: String, val status: String, val totalAmount: Long, val balanceAmount: Long)

class TossApiException(val httpStatus: Int, val code: String) : RuntimeException("$httpStatus $code")

class PgTimeoutException : RuntimeException("PG timeout")

/** 토스 응답을 사가가 쓰는 세 갈래로 나눕니다. 애매하면 UNKNOWN(예약 유지 + 같은 키로 대조)이 안전한 쪽입니다. */
enum class PgResult { APPROVED, DECLINED, UNKNOWN }

object TossCodes {
    /** 돈이 나가지 않았고, 같은 orderId로는 다시 승인될 수 없음 → 쿠폰 해제 */
    val FINAL_FAILURE = setOf("REJECT_CARD_PAYMENT", "NOT_FOUND_PAYMENT_SESSION")

    fun ofStatus(status: String?): PgResult? = when (status) {
        "DONE", "CANCELED", "PARTIAL_CANCELED" -> PgResult.APPROVED
        "ABORTED", "EXPIRED" -> PgResult.DECLINED
        else -> null // READY / IN_PROGRESS / 없음: 아직 승인 안 됨, 같은 키로 승인을 다시 보낼 수 있음
    }
}

/**
 * 메모리 가짜 토스. 문서에서 확인한 동작만 흉내 냅니다.
 * - 결제창 인증(authenticate) 뒤 10분 안에 confirm하지 않으면 EXPIRED, 승인은 404 NOT_FOUND_PAYMENT_SESSION
 * - 같은 Idempotency-Key 재요청은 첫 응답 그대로(오류 응답 포함), 처리 중이면 409 IDEMPOTENT_REQUEST_PROCESSING
 * - 이미 DONE인 결제를 새 키로 다시 승인하면 400 ALREADY_PROCESSED_PAYMENT
 * 가정(문서에서 확인 못 함): 같은 키·다른 본문은 400 INVALID_REQUEST로 거절. 금액 불일치도 400 INVALID_REQUEST.
 */
class FakePaymentGateway(
    private val clock: Clock,
    /** 부하 측정용 응답 지연(가정 값, 토스 실제 지연은 문서에 없음). 잠금 밖에서 잠듭니다. */
    private val latency: Duration = Duration.ZERO,
) : PaymentGateway {
    enum class Fault { DECLINE, TIMEOUT_BEFORE, TIMEOUT_AFTER_APPROVE, PROCESSING, PROVIDER_ERROR }

    private class Payment(val paymentKey: String, val orderId: String, val amount: Long, val authAt: Instant) {
        var status = "IN_PROGRESS"
        var canceled = 0L
        fun view() = TossPayment(paymentKey, orderId, status, amount, amount - canceled)
    }

    private val byOrderId = ConcurrentHashMap<String, Payment>()
    private val idem = ConcurrentHashMap<String, Result<TossPayment>>() // "POST path|key" → 첫 응답
    private val faults = ConcurrentLinkedQueue<Fault>()
    val confirmCalls = AtomicInteger()
    /** true면 토스에 아예 닿지 않음(모든 호출이 타임아웃) */
    @Volatile var down = false

    fun inject(vararg f: Fault) = faults.addAll(f)
    fun canceledAmount(orderId: String) = byOrderId[orderId]?.canceled ?: 0
    fun reset() { byOrderId.clear(); idem.clear(); faults.clear(); confirmCalls.set(0); down = false }

    /** 테스트 전용: 사용자가 결제창에서 인증을 마침 → successUrl로 받을 paymentKey */
    fun authenticate(orderId: String, amount: Long): String {
        val key = "tpk_" + UUID.randomUUID().toString().replace("-", "")
        byOrderId[orderId] = Payment(key, orderId, amount, clock.instant())
        return key
    }

    override fun confirm(paymentKey: String, orderId: String, amount: Long, idempotencyKey: String): TossPayment {
        if (!latency.isZero) Thread.sleep(latency.toMillis())
        return synchronized(this) { confirmLocked(paymentKey, orderId, amount, idempotencyKey) }
    }

    private fun confirmLocked(paymentKey: String, orderId: String, amount: Long, idempotencyKey: String): TossPayment {
        confirmCalls.incrementAndGet()
        if (down) throw PgTimeoutException()
        val idemKey = "confirm|$idempotencyKey"
        idem[idemKey]?.let { return it.getOrThrow() }
        when (faults.poll()) {
            Fault.TIMEOUT_BEFORE -> throw PgTimeoutException()
            Fault.PROCESSING -> throw TossApiException(409, "IDEMPOTENT_REQUEST_PROCESSING")
            Fault.PROVIDER_ERROR -> throw TossApiException(400, "PROVIDER_ERROR") // 일시 오류: 결제는 IN_PROGRESS 그대로
            Fault.DECLINE -> return remember(idemKey) { byOrderId[orderId]?.status = "ABORTED"; throw TossApiException(403, "REJECT_CARD_PAYMENT") }
            Fault.TIMEOUT_AFTER_APPROVE -> { remember(idemKey) { approve(paymentKey, orderId, amount) }; throw PgTimeoutException() }
            null -> {}
        }
        return remember(idemKey) { approve(paymentKey, orderId, amount) }
    }

    private fun approve(paymentKey: String, orderId: String, amount: Long): TossPayment {
        val p = byOrderId[orderId]?.takeIf { it.paymentKey == paymentKey } ?: throw TossApiException(404, "NOT_FOUND_PAYMENT_SESSION")
        expireIfLate(p)
        if (p.status == "EXPIRED") throw TossApiException(404, "NOT_FOUND_PAYMENT_SESSION")
        if (p.status != "IN_PROGRESS") throw TossApiException(400, "ALREADY_PROCESSED_PAYMENT")
        if (p.amount != amount) throw TossApiException(400, "INVALID_REQUEST")
        p.status = "DONE"
        return p.view()
    }

    override fun getByOrderId(orderId: String): TossPayment? = if (down) throw PgTimeoutException() else byOrderId[orderId]?.also { expireIfLate(it) }?.view()

    @Synchronized
    override fun cancel(paymentKey: String, cancelReason: String, cancelAmount: Long, idempotencyKey: String): TossPayment =
        idem["cancel|$idempotencyKey"]?.getOrThrow() ?: remember("cancel|$idempotencyKey") {
            require(cancelReason.isNotBlank())
            val p = byOrderId.values.firstOrNull { it.paymentKey == paymentKey } ?: throw TossApiException(404, "NOT_FOUND_PAYMENT")
            if (p.status !in setOf("DONE", "PARTIAL_CANCELED")) throw TossApiException(400, "NOT_CANCELABLE_PAYMENT")
            if (p.canceled + cancelAmount > p.amount) throw TossApiException(400, "NOT_CANCELABLE_AMOUNT")
            p.canceled += cancelAmount
            p.status = if (p.canceled == p.amount) "CANCELED" else "PARTIAL_CANCELED"
            p.view()
        }

    /** 인증 후 10분 안에 승인하지 않으면 만료(토스 reference·웹훅 문서). */
    private fun expireIfLate(p: Payment) {
        if (p.status == "IN_PROGRESS" && clock.instant().isAfter(p.authAt.plus(Duration.ofMinutes(10)))) p.status = "EXPIRED"
    }

    private fun remember(key: String, block: () -> TossPayment): TossPayment {
        val r = runCatching(block)
        idem[key] = r
        return r.getOrThrow()
    }
}
