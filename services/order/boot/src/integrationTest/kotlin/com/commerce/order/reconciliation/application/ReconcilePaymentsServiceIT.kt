package com.commerce.order.reconciliation.application

import com.commerce.order.FaultyTossPayments.Fault
import com.commerce.order.OrderIntegrationTest
import com.commerce.order.reconciliation.domain.ReconciliationIssue
import com.commerce.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration

class ReconcilePaymentsServiceIT : OrderIntegrationTest() {
    @Autowired lateinit var reconcileTransactionsService: ReconcileTransactionsService

    @Test
    fun `PG에서 이미 전액 취소한 결제는 웹훅과 대사를 거쳐도 주문을 승인하지 않는다`() {
        val orderId = orderOf(1, product(20_000) to 1)
        fakeTossPayments.inject(Fault.TIMEOUT_AFTER_APPROVE)
        val paid = pay(orderId = orderId, userId = 1)
        val attemptId = checkNotNull(paid.attemptId)
        fakeTossPayments.cancel(
            paymentKey = paymentKey(attemptId),
            cancelReason = "PG에서 전액 취소",
            cancelAmount = 20_000,
            idempotencyKey = "test-full-cancel",
        )
        val hook = mapOf("eventType" to "PAYMENT_STATUS_CHANGED", "data" to mapOf("orderId" to attemptId))
        orderApi.post("/api/v1/webhooks/toss", hook).status shouldBe 200
        orderStatus(orderId) shouldBe "PAYING"

        TestClock.advance(Duration.ofMinutes(2))
        reconcilePaymentsService()
        reconcileTransactionsService().issues shouldBe mapOf(ReconciliationIssue.CANCEL_MISMATCH to 1)
        orderDatabase
            .sql("SELECT action FROM reconciliation_items WHERE attempt_id = ?")
            .param(attemptId)
            .query(String::class.java)
            .single() shouldBe "사람 확인"
        attempts(orderId).single().status shouldBe "UNKNOWN"
        orderStatus(orderId) shouldBe "PAYING"
        orderEventData(orderId = orderId, type = "ORDER_PAID") shouldBe emptyList()
        fakeTossPayments.confirmCalls.get() shouldBe 1
    }

    @Test
    fun `승인 응답을 잃으면 예약을 유지하고 대조로 결제 완료를 확인한다`() {
        val productId = product(20_000)
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, productId to 1)
        fakeTossPayments.inject(Fault.TIMEOUT_AFTER_APPROVE)

        val paid = pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        paid.code shouldBe "PAYMENT_UNKNOWN"
        attempts(orderId).single().status shouldBe "UNKNOWN"
        couponStatus(userCouponId) shouldBe "RESERVED"

        TestClock.advance(Duration.ofMinutes(20))
        expireUnpaidOrdersService() shouldBe 0
        orderStatus(orderId) shouldBe "PAYING"
        couponStatus(userCouponId) shouldBe "RESERVED"

        reconcilePaymentsService()
        orderStatus(orderId) shouldBe "PAID"
        relayAll()
        couponStatus(userCouponId) shouldBe "USED"
        fakeTossPayments.confirmCalls.get() shouldBe 1
    }

    @Test
    fun `PG에 닿기 전에 끊긴 승인은 같은 멱등키로 다시 보낸다`() {
        val orderId = orderOf(1, product(20_000) to 1)
        fakeTossPayments.inject(Fault.TIMEOUT_BEFORE)
        pay(
            orderId = orderId,
            userId = 1,
        ).code shouldBe "PAYMENT_UNKNOWN"
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePaymentsService()
        orderStatus(orderId) shouldBe "PAID"
    }

    @Test
    fun `주문 만료 작업이 늦어도 예약 상한을 지난 결제는 승인을 재전송하지 않는다`() {
        val orderId = orderOf(1, product(20_000) to 1)
        TestClock.advance(Duration.ofMinutes(14))
        fakeTossPayments.inject(Fault.CARD_COMPANY_TIMEOUT)
        pay(orderId = orderId, userId = 1).code shouldBe "PAYMENT_UNKNOWN"
        TestClock.advance(Duration.ofMinutes(16))

        reconcilePaymentsService()

        fakeTossPayments.confirmCalls.get() shouldBe 1
        orderEventData(orderId, "ORDER_PAID") shouldBe emptyList()
        expireUnpaidOrdersService()
        orderStatus(orderId) shouldBe "EXPIRED"
    }

    @Test
    fun `PG 조회가 계속 실패해도 예약 상한이 되면 주문을 닫고 재고와 쿠폰을 반환한다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val productId = product(20_000, availableQuantity = 1)
        val orderId = orderOf(1, productId to 1)
        fakeTossPayments.inject(Fault.TIMEOUT_BEFORE)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        ).code shouldBe "PAYMENT_UNKNOWN"
        fakeTossPayments.down = true
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePaymentsService()
        attempts(orderId).single().status shouldBe "UNKNOWN"
        TestClock.advance(Duration.ofMinutes(28))
        expireUnpaidOrdersService() shouldBe 1
        reconcilePaymentsService()
        relayAll()

        orderStatus(orderId) shouldBe "EXPIRED"
        availableQuantity(productId) shouldBe 1
        couponStatus(userCouponId) shouldBe "ISSUED"
        fakeTossPayments.confirmCalls.get() shouldBe 1
    }

    @Test
    fun `인증 10분이 지나도록 승인이 안 닿았으면 최종 실패로 보고 쿠폰을 푼다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        fakeTossPayments.inject(Fault.TIMEOUT_BEFORE)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        ).code shouldBe "PAYMENT_UNKNOWN"
        TestClock.advance(Duration.ofMinutes(11))
        reconcilePaymentsService()
        orderStatus(orderId) shouldBe "PENDING"
        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"
    }

    @Test
    fun `처리 중 응답은 결과 불명으로 보고 같은 키로 다시 보내 승인한다`() {
        val orderId = orderOf(1, product(20_000) to 1)
        fakeTossPayments.inject(Fault.PROCESSING)
        pay(
            orderId = orderId,
            userId = 1,
        ).code shouldBe "PAYMENT_UNKNOWN"
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePaymentsService()
        orderStatus(orderId) shouldBe "PAID"
    }

    @Test
    fun `PG 일시 오류를 카드 거절로 오해해 쿠폰을 풀지 않는다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        fakeTossPayments.inject(Fault.PROVIDER_ERROR)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        ).code shouldBe "PAYMENT_UNKNOWN"
        couponStatus(userCouponId) shouldBe "RESERVED"
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePaymentsService()
        relayAll()
        couponStatus(userCouponId) shouldBe "USED"
    }
}
