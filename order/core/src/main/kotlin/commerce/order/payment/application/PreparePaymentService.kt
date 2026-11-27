package commerce.order.payment.application

import commerce.order.order.application.exception.OrderNotFoundException
import commerce.order.order.application.port.OrderRepository
import commerce.order.order.domain.OrderStatus
import commerce.order.outbox.application.port.CouponPort
import commerce.order.outbox.domain.ReleaseReason
import commerce.order.outbox.domain.ReserveResult
import commerce.order.outbox.domain.usageIdOf
import commerce.order.payment.application.dto.Attempt
import commerce.order.payment.application.dto.PayResult
import commerce.order.payment.application.exception.AttemptInProgressException
import commerce.order.payment.application.exception.OrderExpiredException
import commerce.order.payment.application.exception.OrderNotPayableException
import commerce.order.payment.application.port.PaymentAttemptRepository
import commerce.order.payment.domain.AttemptStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.util.UUID

// 결제 사가(토스페이먼츠 기준). 주문 서비스가 이끌고, 쿠폰을 푸는 결정도 여기서만 내립니다(51 결론 1).
// 1) prepare : 시도 생성(RESERVING) → 쿠폰 reserve(최종 금액으로 검증, 할인 고정) → READY, 결제창에 넣을 금액 반환
// 2) 사용자  : 결제창에서 인증 → successUrl로 paymentKey, orderId(=attemptId), amount
// 3) confirm : 금액 대조(변조 방지) → PENDING→PAYING 조건부 전이 → PG 승인 → PAID + outbox(confirm)
@Service
class PreparePaymentService(
    private val orders: OrderRepository,
    private val attempts: PaymentAttemptRepository,
    private val coupon: CouponPort,
    private val releaser: AttemptReleaseHandler,
    private val clock: Clock,
    private val tx: TransactionTemplate,
) {
    operator fun invoke(orderId: Long, userId: Long, userCouponId: Long?): PayResult {
        val (a, total) = openAttempt(orderId, userId, userCouponId)
        if (a.status == AttemptStatus.READY) return PayResult(200, "READY", a.id, a.amount) // 결제창 재진입: 같은 시도
        var discount = 0L
        if (userCouponId != null) {
            when (val r = coupon.reserve(userCouponId, orderId, a.id, userId, total)) {
                is ReserveResult.Reserved -> discount = r.discountAmount
                is ReserveResult.Refused -> {
                    tx.execute { releaser.release(orderId, a.id, null, setOf(AttemptStatus.RESERVING), ReleaseReason.PAYMENT_FAILED) } // 예약 안 됨 → 그냥 닫음
                    return PayResult(r.status, r.reason, a.id)
                }
                ReserveResult.Unknown -> {
                    // 예약됐는지 모름. 결제는 진행하지 않고(51 §6 마지막 행) 같은 usageId로 해제를 보냅니다.
                    tx.execute { releaser.release(orderId, a.id, a.usageId, setOf(AttemptStatus.RESERVING), ReleaseReason.PAYMENT_FAILED) }
                    return PayResult(503, "COUPON_UNAVAILABLE", a.id)
                }
            }
        }
        val amount = total - discount
        if (amount <= 0) {
            // 할인이 주문 금액 전부면 PG로 보낼 금액이 없습니다(토스는 0원 결제를 받지 않음). 예약한 쿠폰을 풀고 거절합니다.
            // shortcut: 0원 주문 완료(PG 없이 PAID) 경로는 없음. 필요하면 "결제 없이 확정" 갈래를 따로 둡니다.
            tx.execute { releaser.release(orderId, a.id, a.usageId, setOf(AttemptStatus.RESERVING), ReleaseReason.PAYMENT_FAILED) }
            return PayResult(422, "AMOUNT_TOO_SMALL", a.id)
        }
        // 그 사이 만료 배치가 시도를 RELEASING으로 가져갔으면 false
        if (!attempts.ready(a.id, discount, amount, clock.instant())) return PayResult(409, "ORDER_EXPIRED", a.id)
        return PayResult(200, "READY", a.id, amount)
    }

    /**
     * 주문 행을 잠그고 "닫히지 않은 시도가 없을 때만" 새 시도를 엽니다(51 §2: 한 주문에 활성 시도 하나).
     * 같은 쿠폰의 READY 시도가 있으면 그것을 돌려줍니다.
     */
    private fun openAttempt(orderId: Long, userId: Long, userCouponId: Long?): Pair<Attempt, Long> = tx.execute {
        val o = orders.lock(orderId, userId) ?: throw OrderNotFoundException()
        val now = clock.instant()
        if (o.status != OrderStatus.PENDING) throw OrderNotPayableException()
        if (!o.payDeadline.isAfter(now)) throw OrderExpiredException()
        attempts.openAttempts(orderId).firstOrNull()?.let {
            if (it.status == AttemptStatus.READY && it.userCouponId == userCouponId) return@execute it to o.total
            throw AttemptInProgressException()
        }
        val id = UUID.randomUUID().toString()
        val usageId = userCouponId?.let { usageIdOf(id, it) }
        attempts.create(id, orderId, userCouponId, usageId, now)
        Attempt(id, orderId, AttemptStatus.RESERVING, userCouponId, usageId, 0, null) to o.total
    }!!
}
