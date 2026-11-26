package commerce.order.infra.toss

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

/**
 * 토스페이먼츠 코어 API 모양의 클라이언트(2026-11-26 확인, 문서 59 §6). 가짜(FakeTossPayments)와 나중에 붙일 실제 HTTP 구현이 같은 모양입니다.
 * 사가는 이것을 직접 모르고, TossPaymentAdapter가 PaymentGatewayPort로 바꿔 줍니다.
 * - confirm      = POST /v1/payments/confirm {paymentKey, orderId, amount} + Idempotency-Key
 * - getByOrderId = GET  /v1/payments/orders/{orderId}   (없으면 null)
 * - cancel       = POST /v1/payments/{paymentKey}/cancel {cancelReason, cancelAmount} + Idempotency-Key
 * 토스 orderId는 결제마다 고유해야 하므로 우리 주문 ID가 아니라 paymentAttemptId를 넣습니다.
 * 출처: https://docs.tosspayments.com/reference , https://docs.tosspayments.com/reference/using-api/idempotency-key
 */
interface TossPaymentsClient {
    /** @throws TossApiException 토스가 오류로 답함 @throws PgTimeoutException 응답을 못 받음(결과 모름) */
    fun confirm(paymentKey: String, orderId: String, amount: Long, idempotencyKey: String): TossPayment
    fun getByOrderId(orderId: String): TossPayment?
    fun cancel(paymentKey: String, cancelReason: String, cancelAmount: Long, idempotencyKey: String): TossPayment
    /** GET /v1/transactions?startDate&endDate: 승인·취소마다 거래 하나(페이지는 startingAfter·limit, 여기서는 한 번에) */
    fun transactions(from: Instant, to: Instant): List<TossTransaction>
    /** GET /v1/settlements?startDate&endDate(soldDate 기준): 결제 다음 날부터 조회됨 */
    fun settlements(soldDate: java.time.LocalDate): List<TossSettlement>
}

/** 거래 하나. status: DONE(승인) / CANCELED·PARTIAL_CANCELED(취소). amount는 그 거래의 금액(양수). */
data class TossTransaction(val transactionKey: String, val paymentKey: String, val orderId: String, val status: String, val amount: Long, val transactionAt: Instant)

/** 정산 한 줄. 취소 거래는 amount·fees·payOutAmount가 음수(가정: 문서에서 부호를 확인 못 함). */
data class TossSettlement(val paymentKey: String, val orderId: String, val transactionKey: String, val amount: Long, val fees: Long, val payOutAmount: Long, val soldDate: java.time.LocalDate)

/** Payment 객체 중 쓰는 필드. status: READY, IN_PROGRESS, DONE, CANCELED, PARTIAL_CANCELED, ABORTED, EXPIRED */
data class TossPayment(val paymentKey: String, val orderId: String, val status: String, val totalAmount: Long, val balanceAmount: Long)

class TossApiException(val httpStatus: Int, val code: String) : RuntimeException("$httpStatus $code")

class PgTimeoutException : RuntimeException("PG timeout")

/**
 * 메모리 가짜 토스. 문서에서 확인한 동작만 흉내 냅니다.
 * - 결제창 인증(authenticate) 뒤 10분 안에 confirm하지 않으면 EXPIRED, 승인은 404 NOT_FOUND_PAYMENT_SESSION
 * - 같은 Idempotency-Key 재요청은 첫 응답 그대로(오류 응답 포함), 처리 중이면 409 IDEMPOTENT_REQUEST_PROCESSING
 * - 이미 DONE인 결제를 새 키로 다시 승인하면 400 ALREADY_PROCESSED_PAYMENT
 * 가정(문서에서 확인 못 함): 같은 키·다른 본문은 400 INVALID_REQUEST로 거절. 금액 불일치도 400 INVALID_REQUEST.
 */
class FakeTossPayments(
    private val clock: Clock,
    /** 부하 측정용 응답 지연(가정 값, 토스 실제 지연은 문서에 없음). 잠금 밖에서 잠듭니다. */
    private val latency: Duration = Duration.ZERO,
) : TossPaymentsClient {
    /**
     * - CARD_COMPANY_TIMEOUT: 토스→카드사 응답이 늦음. 500 FAILED_CARD_COMPANY_RESPONSE를 돌려주고 결제는 IN_PROGRESS로 남음.
     *   카드사 결론은 나중에 resolveCardCompany(승인/실패)로 납니다. 같은 키 재요청은 첫 응답(500) 그대로.
     * - CARD_COMPANY_REJECT: 403 REJECT_CARD_COMPANY(카드사가 승인 거절)
     */
    enum class Fault { DECLINE, TIMEOUT_BEFORE, TIMEOUT_AFTER_APPROVE, PROCESSING, PROVIDER_ERROR, CARD_COMPANY_TIMEOUT, CARD_COMPANY_REJECT }

    private class Payment(val paymentKey: String, val orderId: String, val amount: Long, val authAt: Instant) {
        var status = "IN_PROGRESS"
        var canceled = 0L
        var cardPending = false // 카드사 결론 대기 중: 10분 만료를 적용하지 않음
        fun view() = TossPayment(paymentKey, orderId, status, amount, amount - canceled)
    }

    /** 정산 수수료율(가정 값 2%, 계약마다 다름) */
    private val feeRate = 0.02
    private val txs = java.util.concurrent.CopyOnWriteArrayList<TossTransaction>()
    private fun recordTx(p: Payment, status: String, amount: Long) {
        txs.add(TossTransaction("tx_" + UUID.randomUUID().toString().take(12), p.paymentKey, p.orderId, status, amount, clock.instant()))
    }

    private val byOrderId = ConcurrentHashMap<String, Payment>()
    private val idem = ConcurrentHashMap<String, Result<TossPayment>>() // "POST path|key" → 첫 응답
    private val faults = ConcurrentLinkedQueue<Fault>()
    val confirmCalls = AtomicInteger()
    /** true면 토스에 아예 닿지 않음(모든 호출이 타임아웃) */
    @Volatile var down = false

    fun inject(vararg f: Fault) = faults.addAll(f)
    fun canceledAmount(orderId: String) = byOrderId[orderId]?.canceled ?: 0
    fun reset() { byOrderId.clear(); idem.clear(); faults.clear(); txs.clear(); confirmCalls.set(0); down = false }

    /** 테스트 전용: 카드사 결론이 남(지연됐던 승인 요청의 결과) */
    @Synchronized
    fun resolveCardCompany(orderId: String, approved: Boolean) {
        val p = byOrderId[orderId]!!
        check(p.cardPending)
        p.cardPending = false
        p.status = if (approved) "DONE" else "ABORTED"
        if (approved) recordTx(p, "DONE", p.amount)
    }

    /** 테스트 전용: 우리 기록과 상관없이 토스에서 승인이 난 상태를 만듦(대사가 잡아야 할 불일치 흉내) */
    @Synchronized
    fun forceApprove(orderId: String) {
        val p = byOrderId[orderId]!!
        p.status = "DONE"
        recordTx(p, "DONE", p.amount)
    }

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
            Fault.CARD_COMPANY_TIMEOUT -> return remember(idemKey) {
                byOrderId[orderId]?.cardPending = true
                throw TossApiException(500, "FAILED_CARD_COMPANY_RESPONSE")
            }
            Fault.CARD_COMPANY_REJECT -> return remember(idemKey) { byOrderId[orderId]?.status = "ABORTED"; throw TossApiException(403, "REJECT_CARD_COMPANY") }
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
        recordTx(p, "DONE", amount)
        return p.view()
    }

    override fun getByOrderId(orderId: String): TossPayment? = if (down) throw PgTimeoutException() else byOrderId[orderId]?.also { expireIfLate(it) }?.view()

    @Synchronized
    override fun cancel(paymentKey: String, cancelReason: String, cancelAmount: Long, idempotencyKey: String): TossPayment =
        idem["cancel|$idempotencyKey"]?.getOrThrow() ?: remember("cancel|$idempotencyKey") {
            require(cancelReason.isNotBlank())
            val p = byOrderId.values.firstOrNull { it.paymentKey == paymentKey } ?: throw TossApiException(404, "NOT_FOUND_PAYMENT")
            if (p.status == "CANCELED") throw TossApiException(400, "ALREADY_CANCELED_PAYMENT")
            if (p.status !in setOf("DONE", "PARTIAL_CANCELED")) throw TossApiException(400, "NOT_CANCELABLE_PAYMENT")
            if (p.canceled + cancelAmount > p.amount) throw TossApiException(400, "NOT_CANCELABLE_AMOUNT")
            p.canceled += cancelAmount
            p.status = if (p.canceled == p.amount) "CANCELED" else "PARTIAL_CANCELED"
            recordTx(p, p.status, cancelAmount)
            p.view()
        }

    override fun transactions(from: Instant, to: Instant) =
        if (down) throw PgTimeoutException() else txs.filter { !it.transactionAt.isBefore(from) && it.transactionAt.isBefore(to) }.sortedBy { it.transactionAt }

    /** 거래일(KST) 다음 날부터 조회되는 정산. 수수료는 원 단위 반올림(가정). */
    override fun settlements(soldDate: java.time.LocalDate): List<TossSettlement> {
        val zone = java.time.ZoneId.of("Asia/Seoul")
        if (!soldDate.isBefore(java.time.LocalDate.ofInstant(clock.instant(), zone))) return emptyList()
        return txs.filter { java.time.LocalDate.ofInstant(it.transactionAt, zone) == soldDate }.map {
            val sign = if (it.status == "DONE") 1 else -1
            val amount = sign * it.amount
            val fees = Math.round(amount * feeRate)
            TossSettlement(it.paymentKey, it.orderId, it.transactionKey, amount, fees, amount - fees, soldDate)
        }
    }

    /** 인증 후 10분 안에 승인하지 않으면 만료(토스 reference·웹훅 문서). 카드사 결론 대기 중이면 만료하지 않음. */
    private fun expireIfLate(p: Payment) {
        if (p.status == "IN_PROGRESS" && !p.cardPending && clock.instant().isAfter(p.authAt.plus(Duration.ofMinutes(10)))) p.status = "EXPIRED"
    }

    private fun remember(key: String, block: () -> TossPayment): TossPayment {
        val r = runCatching(block)
        idem[key] = r
        return r.getOrThrow()
    }
}
