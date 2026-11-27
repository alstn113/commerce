package commerce.order.payment.application

import commerce.order.order.application.port.OrderRepository
import commerce.order.payment.application.dto.PayResult
import commerce.order.payment.application.exception.AttemptNotFoundException
import commerce.order.payment.application.port.PaymentAttemptRepository
import commerce.order.payment.application.port.PaymentGatewayPort
import commerce.order.payment.domain.AttemptStatus
import commerce.order.payment.domain.DiscountAllocator
import commerce.order.payment.domain.PaymentOutcome
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock

@Service
class ConfirmPaymentService(
    private val orders: OrderRepository,
    private val attempts: PaymentAttemptRepository,
    private val pg: PaymentGatewayPort,
    private val results: PaymentResultHandler,
    private val clock: Clock,
    private val tx: TransactionTemplate,
) {
    operator fun invoke(orderId: Long, userId: Long, attemptId: String, paymentKey: String, amount: Long): PayResult {
        startPaying(orderId, userId, attemptId, paymentKey, amount)?.let { return it }
        val outcome = pg.confirm(paymentKey, attemptId, amount)
        if (outcome == PaymentOutcome.UNKNOWN) {
            // 승인됐는지 모름. 쿠폰 예약은 그대로 두고(풀면 "할인 없이 승인된 주문"이 생길 수 있음) 대조로 넘깁니다.
            attempts.move(attemptId, setOf(AttemptStatus.PAYING), AttemptStatus.UNKNOWN, clock.instant())
            return PayResult(202, "PAYMENT_UNKNOWN", attemptId)
        }
        results.apply(attemptId, outcome)
        return if (outcome == PaymentOutcome.APPROVED) PayResult(200, "PAID", attemptId, amount) else PayResult(402, "CARD_DECLINED", attemptId)
    }

    /**
     * 51 §4-2의 핵심: PENDING → PAYING 조건부 전이. 만료 배치와 둘 중 하나만 성공합니다.
     * 전이에 성공한 시도만 PG를 부릅니다. 할인 안분도 여기서 고정합니다. @return null이면 진행
     */
    private fun startPaying(orderId: Long, userId: Long, attemptId: String, paymentKey: String, amount: Long): PayResult? = tx.execute {
        orders.lock(orderId, userId) ?: throw AttemptNotFoundException() // 잠금 순서 orders → attempts
        val a = attempts.lock(attemptId)?.takeIf { it.orderId == orderId } ?: throw AttemptNotFoundException()
        if (a.status != AttemptStatus.READY) return@execute PayResult(409, "ATTEMPT_NOT_READY", attemptId)
        // successUrl의 amount는 클라이언트가 바꿀 수 있으므로 서버가 저장한 금액과 대조합니다(토스 위젯 연동 가이드).
        if (a.amount != amount) return@execute PayResult(400, "AMOUNT_TAMPERED", attemptId)
        val now = clock.instant()
        if (!orders.startPaying(orderId, attemptId, a.discount, now)) return@execute PayResult(409, "ORDER_EXPIRED", attemptId) // 시도는 READY로 남고 배치가 해제
        attempts.startPaying(attemptId, paymentKey, now)
        val units = orders.units(orderId)
        val discounts = DiscountAllocator.allocate(units.map { it.price }, a.discount)
        orders.applyDiscounts(units.indices.associate { units[it].id to discounts[it] })
        null
    }
}
