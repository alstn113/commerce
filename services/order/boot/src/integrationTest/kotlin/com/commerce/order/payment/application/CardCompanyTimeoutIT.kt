package com.commerce.order.payment.application

import com.commerce.order.FaultyTossPayments.Fault
import com.commerce.order.OrderIntegrationTest
import com.commerce.order.reconciliation.application.ReconcileExpiredOrderPaymentsService
import com.commerce.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration

class CardCompanyTimeoutIT : OrderIntegrationTest() {
    @Autowired lateinit var reconcileExpiredOrderPaymentsService: ReconcileExpiredOrderPaymentsService

    @Test
    fun `카드사 응답이 늦으면 결과 불명으로 쿠폰·재고를 쥐고 카드사가 승인하면 대조가 결제 완료로 맞춘다`() {
        val productId = product(
            price = 20_000,
            availableQuantity = 1,
        )
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, productId to 1)
        fakeTossPayments.inject(Fault.CARD_COMPANY_TIMEOUT)
        val paid = pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        paid.code shouldBe "PAYMENT_UNKNOWN"
        couponStatus(userCouponId) shouldBe "RESERVED"
        availableQuantity(productId) shouldBe 0

        TestClock.advance(Duration.ofMinutes(2))
        reconcilePaymentsService()
        orderStatus(orderId) shouldBe "PAYING"

        fakeTossPayments.resolveCardCompany(
            orderId = paid.attemptId!!,
            approved = true,
        )
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePaymentsService()
        orderStatus(orderId) shouldBe "PAID"
        relayAll()
        couponStatus(userCouponId) shouldBe "USED"
    }

    @Test
    fun `카드사가 결국 실패하면 최종 실패로 보고 쿠폰을 푼다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        fakeTossPayments.inject(Fault.CARD_COMPANY_TIMEOUT)
        val paid = pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        fakeTossPayments.resolveCardCompany(
            orderId = paid.attemptId!!,
            approved = false,
        )
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePaymentsService()
        orderStatus(orderId) shouldBe "PENDING"
        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"
    }

    @Test
    fun `카드사가 처리 중이어도 주문을 닫고 나중에 확인한 승인을 취소한다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val productId = product(20_000, availableQuantity = 1)
        val orderId = orderOf(1, productId to 1)
        fakeTossPayments.inject(Fault.CARD_COMPANY_TIMEOUT)
        val paid = pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        val attemptId = checkNotNull(paid.attemptId)
        paid.code shouldBe "PAYMENT_UNKNOWN"
        TestClock.advance(Duration.ofMinutes(30))
        expireUnpaidOrdersService() shouldBe 1
        reconcileExpiredOrderPaymentsService()
        relayAll()

        orderStatus(orderId) shouldBe "EXPIRED"
        availableQuantity(productId) shouldBe 1
        couponStatus(userCouponId) shouldBe "ISSUED"
        fakeTossPayments.confirmCalls.get() shouldBe 1

        fakeTossPayments.resolveCardCompany(
            orderId = attemptId,
            approved = true,
        )
        TestClock.advance(Duration.ofMinutes(2))
        reconcileExpiredOrderPaymentsService()
        TestClock.advance(Duration.ofMinutes(2))
        reconcileExpiredOrderPaymentsService()

        fakeTossPayments.canceledAmount(attemptId) shouldBe 17_000L
        orderStatus(orderId) shouldBe "EXPIRED"
        orderEventData(orderId, "ORDER_PAID") shouldBe emptyList()
    }

    @Test
    fun `카드사가 거절하면 바로 실패로 보고 쿠폰을 푼다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        fakeTossPayments.inject(Fault.CARD_COMPANY_REJECT)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        ).code shouldBe "CARD_DECLINED"
        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"
    }
}
