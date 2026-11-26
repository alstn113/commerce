package commerce.order.application

import commerce.order.domain.AttemptStatus
import commerce.order.domain.CouponCommand
import commerce.order.domain.DiscountAllocator
import commerce.order.domain.OrderEventType
import commerce.order.domain.OrderStatus
import commerce.order.domain.PaymentOutcome
import commerce.order.domain.ReleaseReason
import commerce.order.domain.ReserveResult
import commerce.order.domain.usageIdOf
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.util.UUID

// 결제 사가(토스페이먼츠 기준). 주문 서비스가 이끌고, 쿠폰을 푸는 결정도 여기서만 내립니다(51 결론 1).
// 1) prepare : 시도 생성(RESERVING) → 쿠폰 reserve(최종 금액으로 검증, 할인 고정) → READY, 결제창에 넣을 금액 반환
// 2) 사용자  : 결제창에서 인증 → successUrl로 paymentKey, orderId(=attemptId), amount
// 3) confirm : 금액 대조(변조 방지) → PENDING→PAYING 조건부 전이 → PG 승인 → PAID + outbox(confirm)

/** PG 결론을 주문에 반영합니다. 요청 스레드·대조 배치·웹훅이 동시에 와도 시도 행 잠금과 상태 검사로 한 번만 반영됩니다. */
@Component
class PaymentResultHandler(
    private val orders: OrderRepository,
    private val cart: CartRepository,
    private val attempts: PaymentAttemptRepository,
    private val outbox: CouponOutboxRepository,
    private val releaser: AttemptReleaseHandler,
    private val events: OrderEventRecorder,
    private val clock: Clock,
    private val tx: TransactionTemplate,
) {
    fun apply(attemptId: String, outcome: PaymentOutcome) {
        if (outcome == PaymentOutcome.UNKNOWN) return
        tx.execute {
            val owner = attempts.find(attemptId) ?: return@execute
            orders.lock(owner.orderId) // 잠금 순서 orders → payment_attempts
            val a = attempts.lock(attemptId)!!
            if (!a.status.awaitingPgResult) return@execute
            val now = clock.instant()
            if (outcome == PaymentOutcome.APPROVED) {
                attempts.approve(a.id, a.status, now)
                check(orders.markPaid(a.orderId, a.id))
                if (a.usageId != null) outbox.enqueue(a.orderId, a.usageId, CouponCommand.Confirm(a.discount), now)
                events.record(a.orderId, OrderEventType.PAID, mapOf("paidAmount" to orders.paidAmount(a.orderId), "discountAmount" to a.discount))
                cart.removePurchased(orders.userIdOf(a.orderId), orders.orderedQuantities(a.orderId)) // 산 만큼만 장바구니에서
            } else {
                // 거절: 주문은 다시 결제 가능(PENDING), 쿠폰은 해제. 다른 카드로 재결제하면 새 시도·새 사용 건입니다.
                val back = orders.revertToPending(a.orderId, a.id)
                releaser.release(a.orderId, a.id, a.usageId, setOf(a.status), ReleaseReason.PAYMENT_FAILED)
                if (back) events.record(a.orderId, OrderEventType.PAYMENT_FAILED)
            }
        }
    }
}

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
        // 그 사이 만료 배치가 시도를 RELEASING으로 가져갔으면 false
        if (!attempts.ready(a.id, discount, amount, clock.instant())) return PayResult(409, "ORDER_EXPIRED", a.id)
        return PayResult(200, "READY", a.id, amount)
    }

    /**
     * 주문 행을 잠그고 "닫히지 않은 시도가 없을 때만" 새 시도를 엽니다(51 §2: 한 주문에 활성 시도 하나).
     * 같은 쿠폰의 READY 시도가 있으면 그것을 돌려줍니다.
     */
    private fun openAttempt(orderId: Long, userId: Long, userCouponId: Long?): Pair<Attempt, Long> = tx.execute {
        val o = orders.lock(orderId, userId) ?: throw ApiException(404, "ORDER_NOT_FOUND")
        val now = clock.instant()
        if (o.status != OrderStatus.PENDING) throw ApiException(409, "ORDER_NOT_PAYABLE")
        if (!o.payDeadline.isAfter(now)) throw ApiException(409, "ORDER_EXPIRED")
        attempts.openAttempts(orderId).firstOrNull()?.let {
            if (it.status == AttemptStatus.READY && it.userCouponId == userCouponId) return@execute it to o.total
            throw ApiException(409, "ATTEMPT_IN_PROGRESS")
        }
        val id = UUID.randomUUID().toString()
        val usageId = userCouponId?.let { usageIdOf(id, it) }
        attempts.create(id, orderId, userCouponId, usageId, now)
        Attempt(id, orderId, AttemptStatus.RESERVING, userCouponId, usageId, 0, null) to o.total
    }!!
}

@Service
class AbandonPaymentService(private val attempts: PaymentAttemptRepository, private val orders: OrderRepository, private val releaser: AttemptReleaseHandler, private val tx: TransactionTemplate) {
    /** 결제창 이탈: READY 시도를 닫고 쿠폰을 풉니다. 해제가 확인되면 새 시도를 열 수 있습니다. */
    operator fun invoke(orderId: Long, userId: Long, attemptId: String) {
        tx.execute {
            orders.lock(orderId, userId) ?: throw ApiException(404, "ATTEMPT_NOT_FOUND")
            val a = attempts.find(attemptId)?.takeIf { it.orderId == orderId } ?: throw ApiException(404, "ATTEMPT_NOT_FOUND")
            releaser.release(orderId, attemptId, a.usageId, setOf(AttemptStatus.READY), ReleaseReason.PAYMENT_FAILED)
        }
    }
}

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
        orders.lock(orderId, userId) ?: throw ApiException(404, "ATTEMPT_NOT_FOUND") // 잠금 순서 orders → attempts
        val a = attempts.lock(attemptId)?.takeIf { it.orderId == orderId } ?: throw ApiException(404, "ATTEMPT_NOT_FOUND")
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

/** PAYING/UNKNOWN에 오래 머문 시도를 같은 attemptId로 PG에 대조합니다(51 §4-2). */
@Service
class ReconcilePaymentsService(
    private val attempts: PaymentAttemptRepository,
    private val pg: PaymentGatewayPort,
    private val results: PaymentResultHandler,
    private val policy: PaymentPolicy,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(): Int {
        val now = clock.instant()
        val stuck = attempts.stuck(now.minus(policy.reconcileAfter))
        stuck.forEach { s -> runCatching { reconcileOne(s, now) }.onFailure { log.warn("reconcile {} failed, next round", s.id, it) } }
        return stuck.size
    }

    private fun reconcileOne(s: StuckAttempt, now: Instant) {
        // 결론이 났으면 그대로. 아직 승인 전이면 같은 멱등키로 승인을 다시 보냅니다:
        // 이미 처리됐으면 첫 응답이 오고, 인증 후 10분이 지났으면 만료로 끝납니다. 조회조차 안 되면 결과 불명.
        val outcome = runCatching { pg.outcomeOf(s.id) ?: pg.confirm(s.paymentKey, s.id, s.amount) }.getOrDefault(PaymentOutcome.UNKNOWN)
        if (outcome == PaymentOutcome.UNKNOWN) {
            if (!s.createdAt.isAfter(now.minus(policy.manualReviewAfter)) &&
                attempts.move(s.id, setOf(AttemptStatus.PAYING, AttemptStatus.UNKNOWN), AttemptStatus.MANUAL_REVIEW, now)) {
                log.error("ALERT attempt {} unresolved, handed to manual review (coupon stays RESERVED)", s.id)
            }
            return
        }
        results.apply(s.id, outcome)
    }
}

/**
 * 웹훅 PAYMENT_STATUS_CHANGED. 본문은 믿지 않고 orderId만 꺼내 조회로 다시 확인합니다(토스 웹훅 가이드 권장).
 * 같은 웹훅이 여러 번 와도(최대 7회 재전송) 한 번만 반영됩니다.
 */
@Service
class HandlePaymentWebhookService(private val attempts: PaymentAttemptRepository, private val pg: PaymentGatewayPort, private val results: PaymentResultHandler) {
    operator fun invoke(attemptId: String) {
        val outcome = pg.outcomeOf(attemptId) ?: return
        if (attempts.find(attemptId) != null) results.apply(attemptId, outcome)
    }
}

/** 확정이 거절돼 이행을 멈춘 주문(HOLD): 승인 취소 → CANCELED + release(APPROVAL_CANCELED). 51 §4-3. */
@Service
class CancelHeldOrdersService(
    private val orders: OrderRepository,
    private val pgCancel: PgCancelHandler,
    private val releaser: AttemptReleaseHandler,
    private val events: OrderEventRecorder,
    private val clock: Clock,
    private val tx: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(): Int {
        val ids = orders.heldIds()
        ids.forEach { id -> runCatching { cancelOne(id) }.onFailure { log.error("ALERT hold cancel failed order={}", id, it) } }
        return ids.size
    }

    private fun cancelOne(id: Long) {
        tx.execute {
            // 확정 재시도 중에 일부 수량이 이미 취소됐을 수 있으니, 남은 실결제액만 취소합니다.
            val h = orders.lockHeld(id) ?: return@execute
            // 남은 금액 전부 취소는 망취소와 같은 키(void:)를 씁니다: 어느 경로로 오든 한 결제의 전액 취소는 한 번
            if (h.remainingPaid > 0) pgCancel.cancel("void:${h.attemptId}", h.attemptId, h.paymentKey, h.remainingPaid, "쿠폰 확정 실패로 주문 취소")
            val now = clock.instant()
            orders.restockActiveUnits(id)
            orders.cancelUnits(orders.activeUnits(id).map { it.id }, now)
            orders.markCanceled(id, now, null)
            releaser.release(id, h.attemptId, h.usageId, setOf(AttemptStatus.APPROVED), ReleaseReason.APPROVAL_CANCELED)
            events.record(id, OrderEventType.CANCELED, mapOf("refundAmount" to h.remainingPaid, "reason" to "COUPON_CONFIRM_REJECTED"))
        }
    }
}
