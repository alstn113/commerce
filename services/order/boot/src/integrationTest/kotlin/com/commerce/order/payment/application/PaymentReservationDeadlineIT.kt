package com.commerce.order.payment.application

import com.commerce.order.CouponSimulator
import com.commerce.order.FaultyTossPayments.Fault
import com.commerce.order.OrderIntegrationTest
import com.commerce.order.outbox.domain.CouponCommandType
import com.commerce.order.payment.application.dto.PreparePaymentCommand
import com.commerce.order.reconciliation.application.ReconcileExpiredOrderPaymentsService
import com.commerce.order.reconciliation.presentation.scheduler.ReconcileExpiredOrderPaymentsScheduler
import com.commerce.order.reconciliation.presentation.scheduler.ReconcilePaymentsScheduler
import com.commerce.support.HttpResult
import com.commerce.support.TestClock
import com.commerce.support.eventually
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.sql.Timestamp
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class PaymentReservationDeadlineIT : OrderIntegrationTest() {
    @Autowired lateinit var reconcileExpiredOrderPaymentsService: ReconcileExpiredOrderPaymentsService

    @Autowired lateinit var expiredOrderPaymentRecoveryRepository: ExpiredOrderPaymentRecoveryRepository

    @Autowired lateinit var reconcileExpiredOrderPaymentsScheduler: ReconcileExpiredOrderPaymentsScheduler

    @Autowired lateinit var reconcilePaymentsScheduler: ReconcilePaymentsScheduler

    @Test
    fun `승인 시작 커밋 직후 주문이 만료되면 늦은 승인을 기록하고 잔액을 한 번만 취소한다`() {
        val productId = product(20_000, availableQuantity = 1)
        val userCouponId = issued(templateId = template(), userId = 1)
        val orderId = orderOf(1, productId to 1)
        orderDatabase
            .sql("UPDATE orders SET reservation_deadline = ? WHERE id = ?")
            .params(Timestamp.from(TestClock.instant().plusSeconds(1)), orderId)
            .update()
        fakeTossPayments.beforeConfirm = {
            orderStatus(orderId) shouldBe "PAYING"
            TestClock.advance(Duration.ofSeconds(1))
            expireUnpaidOrdersService() shouldBe 1
        }

        val payment = pay(orderId, 1, userCouponId)
        payment.code shouldBe "ORDER_EXPIRED"
        val attemptId = checkNotNull(payment.attemptId)
        orderDatabase
            .sql("SELECT approved_at IS NOT NULL FROM expired_order_payment_recoveries WHERE attempt_id = ?")
            .param(attemptId)
            .query(Int::class.java)
            .single() shouldBe 1
        reconcileExpiredOrderPaymentsService() shouldBe 1
        TestClock.advance(Duration.ofSeconds(89))
        reconcileExpiredOrderPaymentsService() shouldBe 0
        TestClock.advance(Duration.ofSeconds(1))
        reconcileExpiredOrderPaymentsService() shouldBe 1
        fakeTossPayments.cancelCalls.get() shouldBe 1
        fakeTossPayments.canceledAmount(attemptId) shouldBe 17_000L
        orderStatus(orderId) shouldBe "EXPIRED"
        availableQuantity(productId) shouldBe 1
        orderEventData(orderId, "ORDER_PAID") shouldBe emptyList()
        outboxRows().map { row -> row.first } shouldBe listOf("release")
    }

    @Test
    fun `복구 워커가 재승인을 보낸 뒤 주문이 만료되면 늦은 승인만 한 번 취소한다`() {
        val productId = product(20_000, availableQuantity = 1)
        val userCouponId = issued(templateId = template(), userId = 1)
        val orderId = orderOf(1, productId to 1)
        fakeTossPayments.inject(Fault.TIMEOUT_BEFORE)
        val first = pay(orderId, 1, userCouponId)
        first.code shouldBe "PAYMENT_UNKNOWN"
        val attemptId = checkNotNull(first.attemptId)
        TestClock.advance(Duration.ofMinutes(1))
        orderDatabase
            .sql("UPDATE orders SET reservation_deadline = ? WHERE id = ?")
            .params(Timestamp.from(TestClock.instant().plusSeconds(1)), orderId)
            .update()
        fakeTossPayments.afterConfirm = {
            TestClock.advance(Duration.ofSeconds(1))
            expireUnpaidOrdersService() shouldBe 1
        }

        reconcilePaymentsService() shouldBe 1
        reconcileExpiredOrderPaymentsService() shouldBe 1
        TestClock.advance(Duration.ofSeconds(90))
        reconcileExpiredOrderPaymentsService() shouldBe 1

        fakeTossPayments.cancelCalls.get() shouldBe 1
        fakeTossPayments.canceledAmount(attemptId) shouldBe 17_000L
        orderStatus(orderId) shouldBe "EXPIRED"
        availableQuantity(productId) shouldBe 1
        orderEventData(orderId, "ORDER_PAID") shouldBe emptyList()
        outboxRows().map { row -> row.first } shouldBe listOf("release")
    }

    @Test
    fun `종료 주문의 거래 미발견은 조회 간격을 늘리고 수동 확인 대상도 늦은 승인을 취소한다`() {
        val orderId = orderOf(1, product(20_000) to 1)
        fakeTossPayments.inject(Fault.TIMEOUT_BEFORE)
        val attemptId = checkNotNull(pay(orderId, 1).attemptId)
        TestClock.advance(Duration.ofMinutes(30))
        expireUnpaidOrdersService() shouldBe 1
        fakeTossPayments.hideOrderLookup = true
        for (seconds in listOf(90L, 90L, 600L, 600L, 600L, 3600L)) {
            reconcileExpiredOrderPaymentsService() shouldBe 1
            TestClock.advance(Duration.ofSeconds(seconds - 1))
            reconcileExpiredOrderPaymentsService() shouldBe 0
            TestClock.advance(Duration.ofSeconds(1))
        }
        orderDatabase
            .sql("SELECT missing_checks FROM expired_order_payment_recoveries WHERE attempt_id = ?")
            .param(attemptId)
            .query(Int::class.java)
            .single() shouldBe 6
        fakeTossPayments.hideOrderLookup = false
        fakeTossPayments.forceApprove(attemptId)
        reconcileExpiredOrderPaymentsService() shouldBe 1
        TestClock.advance(Duration.ofSeconds(90))
        reconcileExpiredOrderPaymentsService() shouldBe 1
        fakeTossPayments.canceledAmount(attemptId) shouldBe 20_000L
        fakeTossPayments.cancelCalls.get() shouldBe 1
    }

    @Test
    fun `늦은 승인이 확인되면 연기한 조회를 앞당기고 이전 미발견 응답은 무시한다`() {
        val orderId = orderOf(1, product(20_000) to 1)
        fakeTossPayments.inject(Fault.TIMEOUT_BEFORE)
        val attemptId = checkNotNull(pay(orderId, 1).attemptId)
        TestClock.advance(Duration.ofMinutes(30))
        expireUnpaidOrdersService() shouldBe 1
        val now = TestClock.instant()
        val lease = now.plusSeconds(90)
        val candidate = expiredOrderPaymentRecoveryRepository.findDue(now, 1).single()
        expiredOrderPaymentRecoveryRepository.claim(candidate, now, lease) shouldBe true
        expiredOrderPaymentRecoveryRepository.deferMissing(attemptId, lease, now.plusSeconds(3600), 6) shouldBe true

        expiredOrderPaymentRecoveryRepository.recordApproval(attemptId, now)
        expiredOrderPaymentRecoveryRepository.deferMissing(attemptId, lease, now.plusSeconds(3600), 6) shouldBe false
        val ready = expiredOrderPaymentRecoveryRepository.findDue(now, 1).single()
        ready.attemptId shouldBe attemptId
        ready.missingChecks shouldBe 0
        ready.approvedAt shouldBe now
    }

    @Test
    fun `PG 승인 응답을 돌려주기 전에 주문을 닫으면 승인 API도 만료를 반환한다`() {
        val productId = product(20_000, availableQuantity = 1)
        val userCouponId = issued(templateId = template(), userId = 1)
        val orderId = orderOf(1, productId to 1)
        TestClock.advance(Duration.ofMinutes(14))
        val prepared = preparePaymentService(
            PreparePaymentCommand(orderId = orderId, userId = 1, userCouponId = userCouponId),
        )
        prepared.code shouldBe "READY"
        val body = mapOf(
            "paymentKey" to widget(prepared),
            "paymentAttemptId" to prepared.attemptId,
            "amount" to prepared.amount,
        )
        val pgApproved = CountDownLatch(1)
        val returnResponse = CountDownLatch(1)
        fakeTossPayments.afterConfirm = {
            pgApproved.countDown()
            check(returnResponse.await(WAIT_SECONDS, TimeUnit.SECONDS))
        }

        val worker = Executors.newSingleThreadExecutor()
        try {
            val response = worker.submit<HttpResult> {
                orderApi.asUser(1).post("/api/v1/orders/$orderId/payments/confirm", body)
            }
            pgApproved.await(WAIT_SECONDS, TimeUnit.SECONDS) shouldBe true

            TestClock.advance(Duration.ofMinutes(16).minusSeconds(1))
            expireUnpaidOrdersService() shouldBe 0
            orderStatus(orderId) shouldBe "PAYING"
            availableQuantity(productId) shouldBe 0
            couponStatus(userCouponId) shouldBe "RESERVED"

            TestClock.advance(Duration.ofSeconds(1))
            expireUnpaidOrdersService() shouldBe 1
            availableQuantity(productId) shouldBe 1
            returnResponse.countDown()

            val result = response.get(WAIT_SECONDS, TimeUnit.SECONDS)
            result.status shouldBe 409
            result.map["code"] shouldBe "ORDER_EXPIRED"
        } finally {
            returnResponse.countDown()
            worker.shutdownNow()
        }

        orderStatus(orderId) shouldBe "EXPIRED"
        orderEventData(orderId, "ORDER_PAID") shouldBe emptyList()
        outboxRows().map { row -> row.first } shouldBe listOf("release")
    }

    @Test
    fun `상한 1초 전 확정하면 만료 작업이 재고나 쿠폰을 반환하지 않는다`() {
        val productId = product(20_000, availableQuantity = 1)
        val userCouponId = issued(templateId = template(), userId = 1)
        val orderId = orderOf(1, productId to 1)
        TestClock.advance(Duration.ofMinutes(14))
        fakeTossPayments.afterConfirm = {
            TestClock.advance(Duration.ofMinutes(16).minusSeconds(1))
        }

        pay(orderId = orderId, userId = 1, userCouponId = userCouponId).code shouldBe "PAID"
        TestClock.advance(Duration.ofSeconds(1))

        expireUnpaidOrdersService() shouldBe 0
        availableQuantity(productId) shouldBe 0
        orderStatus(orderId) shouldBe "PAID"
        orderEventData(orderId, "ORDER_PAID").size shouldBe 1
        outboxRows().map { row -> row.first } shouldBe listOf("confirm")
        relayAll()
        couponStatus(userCouponId) shouldBe "USED"
    }

    @Test
    fun `스케줄러가 아직 돌지 않아도 상한에 확인한 승인은 주문에 반영하지 않는다`() {
        val productId = product(20_000, availableQuantity = 1)
        val orderId = orderOf(1, productId to 1)
        TestClock.advance(Duration.ofMinutes(14))
        fakeTossPayments.inject(Fault.TIMEOUT_AFTER_APPROVE)
        val payment = pay(orderId = orderId, userId = 1)
        payment.code shouldBe "PAYMENT_UNKNOWN"
        TestClock.advance(Duration.ofMinutes(16))
        orderStatus(orderId) shouldBe "PAYING"

        val webhook = mapOf(
            "eventType" to "PAYMENT_STATUS_CHANGED",
            "data" to mapOf("orderId" to payment.attemptId),
        )
        orderApi.post("/api/v1/webhooks/toss", webhook).status shouldBe 200

        orderEventData(orderId, "ORDER_PAID") shouldBe emptyList()
        expireUnpaidOrdersService()
        orderStatus(orderId) shouldBe "EXPIRED"
        availableQuantity(productId) shouldBe 1
    }

    @Test
    fun `예약 상한으로 닫은 주문은 쿠폰 해제 발행과 처리 결과를 잃어도 복구한다`() {
        val productId = product(20_000, availableQuantity = 1)
        val userCouponId = issued(templateId = template(), userId = 1)
        val orderId = orderOf(1, productId to 1)
        fakeTossPayments.inject(Fault.TIMEOUT_BEFORE)
        val payment = pay(orderId = orderId, userId = 1, userCouponId = userCouponId)
        payment.code shouldBe "PAYMENT_UNKNOWN"

        TestClock.advance(Duration.ofMinutes(30))
        expireUnpaidOrdersService() shouldBe 1
        faultyCouponCommandPublisher.fail(CouponCommandType.RELEASE)
        relayCouponCommandsService() shouldBe 1

        availableQuantity(productId) shouldBe 1
        couponStatus(userCouponId) shouldBe "RESERVED"
        outboxRows() shouldBe listOf(Triple("release", "PENDING", 1))

        CouponSimulator.loseResults(1)
        TestClock.advance(Duration.ofSeconds(61))
        relayCouponCommandsService() shouldBe 1
        eventually { couponStatus(userCouponId) shouldBe "ISSUED" }
        outboxRows() shouldBe listOf(Triple("release", "SENDING", 2))

        TestClock.advance(Duration.ofSeconds(61))
        relayAll()
        outboxRows() shouldBe listOf(Triple("release", "DONE", 3))
        usageStatus("${payment.attemptId}_$userCouponId") shouldBe "RELEASED"
        expireUnpaidOrdersService() shouldBe 0
        availableQuantity(productId) shouldBe 1
    }

    @Test
    fun `늦은 승인 취소 응답을 잃어도 PG 거래를 조회해 남은 취소 작업을 닫는다`() {
        val productId = product(20_000, availableQuantity = 1)
        val orderId = orderOf(1, productId to 1)
        fakeTossPayments.inject(Fault.TIMEOUT_AFTER_APPROVE)
        val payment = pay(orderId = orderId, userId = 1)
        payment.code shouldBe "PAYMENT_UNKNOWN"
        val attemptId = checkNotNull(payment.attemptId)
        TestClock.advance(Duration.ofMinutes(30))
        expireUnpaidOrdersService() shouldBe 1

        fakeTossPayments.loseNextCancelResponse = true
        reconcileExpiredOrderPaymentsService()

        fakeTossPayments.cancelCalls.get() shouldBe 1
        fakeTossPayments.canceledAmount(attemptId) shouldBe 20_000L
        cancelRequests(attemptId, completed = false) shouldBe 1

        TestClock.advance(Duration.ofHours(3))
        reconcileExpiredOrderPaymentsService()
        reconcileExpiredOrderPaymentsService()

        cancelRequests(attemptId, completed = true) shouldBe 1
        cancelRequests(attemptId, completed = false) shouldBe 0
        fakeTossPayments.cancelCalls.get() shouldBe 1
        fakeTossPayments.confirmCalls.get() shouldBe 1
        orderStatus(orderId) shouldBe "EXPIRED"
        orderEventData(orderId, "ORDER_PAID") shouldBe emptyList()
        availableQuantity(productId) shouldBe 1
    }

    @Test
    fun `기존 취소 요청과 PG 잔액이 다르면 잔액을 남기고 추가 취소를 보내지 않는다`() {
        val orderId = orderOf(1, product(20_000, availableQuantity = 1) to 1)
        fakeTossPayments.inject(Fault.TIMEOUT_AFTER_APPROVE)
        val attemptId = checkNotNull(pay(orderId = orderId, userId = 1).attemptId)
        TestClock.advance(Duration.ofMinutes(30))
        expireUnpaidOrdersService() shouldBe 1

        val paymentKey = orderDatabase
            .sql("SELECT payment_key FROM payment_attempts WHERE id = ?")
            .param(attemptId)
            .query(String::class.java)
            .single()
        orderDatabase
            .sql(
                """
            INSERT INTO pg_cancel_requests (idempotency_key, attempt_id, payment_key, amount, reason, requested_at)
            VALUES (?, ?, ?, 20000, '주문 종료', ?)
            """,
            ).params("void:$attemptId", attemptId, paymentKey, Timestamp.from(TestClock.instant()))
            .update()
        fakeTossPayments.cancel(paymentKey, "고객 요청", 5_000, "external-cancel")

        repeat(2) {
            reconcileExpiredOrderPaymentsService() shouldBe 1
            TestClock.advance(Duration.ofMinutes(2))
        }

        fakeTossPayments.cancelCalls.get() shouldBe 1
        cancelRequests(attemptId, completed = false) shouldBe 1
        orderDatabase
            .sql(
                """
            SELECT observed_balance FROM expired_order_payment_recoveries
            WHERE attempt_id = ? AND next_check_at IS NOT NULL AND balance_checked_at IS NOT NULL
            """,
            ).param(attemptId)
            .query(Long::class.java)
            .single() shouldBe 15_000L
    }

    @Test
    fun `종료 주문이 쌓여도 한 번에 열 건만 조회하고 나머지는 다음 실행에서 처리한다`() {
        val productId = product(20_000, availableQuantity = 11)
        for (userId in 1L..11L) {
            val orderId = orderOf(userId, productId to 1)
            fakeTossPayments.inject(Fault.PROCESSING)
            pay(orderId = orderId, userId = userId).code shouldBe "PAYMENT_UNKNOWN"
        }
        TestClock.advance(Duration.ofMinutes(30))
        expireUnpaidOrdersService() shouldBe 11

        reconcileExpiredOrderPaymentsService() shouldBe 10
        reconcileExpiredOrderPaymentsService() shouldBe 1
        reconcileExpiredOrderPaymentsService() shouldBe 0

        availableQuantity(productId) shouldBe 11
        fakeTossPayments.confirmCalls.get() shouldBe 11
    }

    @Test
    fun `종료 주문의 PG 조회를 기다리는 동안 진행 중 결제를 확정한다`() {
        val productId = product(20_000, availableQuantity = 1)
        val closedOrder = orderOf(1, productId to 1)
        fakeTossPayments.inject(Fault.TIMEOUT_BEFORE)
        pay(orderId = closedOrder, userId = 1).code shouldBe "PAYMENT_UNKNOWN"
        TestClock.advance(Duration.ofMinutes(30))
        expireUnpaidOrdersService() shouldBe 1

        val activeOrder = orderOf(2, productId to 1)
        fakeTossPayments.inject(Fault.TIMEOUT_AFTER_APPROVE)
        pay(orderId = activeOrder, userId = 2).code shouldBe "PAYMENT_UNKNOWN"
        TestClock.advance(Duration.ofMinutes(1))

        val closedLookup = CountDownLatch(1)
        val releaseLookup = CountDownLatch(1)
        fakeTossPayments.beforeLookupByOrderId = {
            closedLookup.countDown()
            check(releaseLookup.await(WAIT_SECONDS, TimeUnit.SECONDS))
        }
        val workers = Executors.newFixedThreadPool(2)
        try {
            val expiredOrderPaymentRun = workers.submit { reconcileExpiredOrderPaymentsScheduler.run() }
            closedLookup.await(WAIT_SECONDS, TimeUnit.SECONDS) shouldBe true
            val activeRun = workers.submit { reconcilePaymentsScheduler.run() }
            activeRun.get(WAIT_SECONDS, TimeUnit.SECONDS)

            orderStatus(activeOrder) shouldBe "PAID"
            orderStatus(closedOrder) shouldBe "EXPIRED"
            expiredOrderPaymentRun.isDone shouldBe false

            releaseLookup.countDown()
            expiredOrderPaymentRun.get(WAIT_SECONDS, TimeUnit.SECONDS)
        } finally {
            releaseLookup.countDown()
            workers.shutdownNow()
        }
    }

    private fun cancelRequests(attemptId: String, completed: Boolean): Int {
        return orderDatabase
            .sql("SELECT COUNT(*) FROM pg_cancel_requests WHERE attempt_id = ? AND (completed_at IS NOT NULL) = ?")
            .params(attemptId, completed)
            .query(Int::class.java)
            .single()
    }

    companion object {
        private const val WAIT_SECONDS = 10L
    }
}
