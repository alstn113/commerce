package commerce.order

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

/**
 * PG 포트. 토스페이먼츠 결제 승인 API 모양을 따릅니다.
 * - confirm  = POST /v1/payments/confirm {paymentKey, orderId, amount}, Idempotency-Key = orderId(= paymentAttemptId)
 * - query    = GET  /v1/payments/orders/{orderId}
 * - cancel   = POST /v1/payments/{paymentKey}/cancel {cancelAmount}, Idempotency-Key = cancelKey
 * 토스의 orderId는 "결제 한 번"마다 고유해야 하므로 우리 주문 ID가 아니라 paymentAttemptId를 넣습니다.
 */
interface PaymentGateway {
    /** @throws PgTimeoutException 결과를 모름 (승인됐을 수도, 안 됐을 수도) */
    fun confirm(paymentKey: String, orderId: String, amount: Long): PgResult
    fun query(orderId: String): PgResult
    fun cancel(paymentKey: String, cancelKey: String, cancelAmount: Long)
}

enum class PgResult { APPROVED, DECLINED, NOT_FOUND }

class PgTimeoutException : RuntimeException("PG timeout")

/**
 * 메모리 가짜 토스. 다음 confirm 호출에 실패를 주입할 수 있습니다.
 * - DECLINE: 카드 거절(결과 저장, 같은 키 재요청도 거절)
 * - TIMEOUT_BEFORE: PG에 닿기 전에 끊김(아무것도 저장 안 됨)
 * - TIMEOUT_AFTER_APPROVE: 승인은 됐는데 응답이 유실됨
 */
class FakePaymentGateway : PaymentGateway {
    enum class Fault { DECLINE, TIMEOUT_BEFORE, TIMEOUT_AFTER_APPROVE }

    private data class Payment(val paymentKey: String, val amount: Long, val result: PgResult, var canceled: Long = 0)

    private val byOrderId = ConcurrentHashMap<String, Payment>()
    private val cancels = ConcurrentHashMap<String, Long>()
    private val faults = ConcurrentLinkedQueue<Fault>()
    val confirmCalls = AtomicInteger()

    fun inject(vararg f: Fault) = faults.addAll(f)
    fun canceledAmount(orderId: String) = byOrderId[orderId]?.canceled ?: 0
    fun reset() { byOrderId.clear(); cancels.clear(); faults.clear(); confirmCalls.set(0) }

    @Synchronized
    override fun confirm(paymentKey: String, orderId: String, amount: Long): PgResult {
        confirmCalls.incrementAndGet()
        byOrderId[orderId]?.let {
            // 같은 멱등키 재요청: 처음 결과를 그대로. 본문이 다르면 토스도 오류를 줍니다.
            require(it.amount == amount && it.paymentKey == paymentKey) { "같은 멱등키에 다른 요청" }
            return it.result
        }
        return when (faults.poll()) {
            Fault.DECLINE -> PgResult.DECLINED.also { byOrderId[orderId] = Payment(paymentKey, amount, it) }
            Fault.TIMEOUT_BEFORE -> throw PgTimeoutException()
            Fault.TIMEOUT_AFTER_APPROVE -> {
                byOrderId[orderId] = Payment(paymentKey, amount, PgResult.APPROVED)
                throw PgTimeoutException()
            }
            null -> PgResult.APPROVED.also { byOrderId[orderId] = Payment(paymentKey, amount, it) }
        }
    }

    override fun query(orderId: String) = byOrderId[orderId]?.result ?: PgResult.NOT_FOUND

    @Synchronized
    override fun cancel(paymentKey: String, cancelKey: String, cancelAmount: Long) {
        if (cancels.containsKey(cancelKey)) return
        val p = byOrderId.values.firstOrNull { it.paymentKey == paymentKey }
        check(p != null && p.result == PgResult.APPROVED) { "승인 없음" }
        check(p.canceled + cancelAmount <= p.amount) { "취소 금액 초과" }
        p.canceled += cancelAmount
        cancels[cancelKey] = cancelAmount
    }
}
