package com.daon.commerce.order.ordering.application

import com.daon.commerce.order.ordering.application.port.OrderRepository
import com.daon.commerce.order.ordering.application.port.UnpaidAttemptReleasePort
import com.daon.commerce.order.payment.application.AttemptReleaseHandler
import com.daon.commerce.order.payment.application.dto.ConfirmPaymentCommand
import com.daon.commerce.order.payment.application.dto.PreparePaymentCommand
import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.TestClock
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration

class ExpireUnpaidOrdersServiceIT : AbstractIntegrationTest() {
    @Autowired lateinit var orderRepository: OrderRepository

    @Autowired lateinit var attemptReleaseHandler: AttemptReleaseHandler

    @Autowired lateinit var orderEventRecorder: OrderEventRecorder

    @Autowired lateinit var transactionTemplate: TransactionTemplate

    @Test
    fun `쿠폰 해제 기록이 실패하면 주문 만료·재고 복구·사건·시도 전이를 함께 되돌린다`() {
        val productId = product(20_000, stock = 1)
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, productId to 1)
        preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = userCouponId,
            ),
        ).code shouldBe "READY"
        TestClock.advance(Duration.ofMinutes(16))
        val eventsBefore = orderEvents(orderId)
        val failingAfterRelease = OrderExpiryHandler(
            orderRepository = orderRepository,
            unpaidAttemptReleasePort = object : UnpaidAttemptReleasePort {
                override fun releaseUnpaid(orderId: Long) {
                    attemptReleaseHandler.releaseUnpaid(orderId)
                    error("해제 outbox 기록 실패")
                }
            },
            orderEventRecorder = orderEventRecorder,
        )

        shouldThrow<IllegalStateException> {
            transactionTemplate.execute {
                failingAfterRelease.expire(
                    orderId = orderId,
                    now = TestClock.instant(),
                )
            }
        }

        orderStatus(orderId) shouldBe "PENDING"
        stock(productId) shouldBe 0
        orderEvents(orderId) shouldBe eventsBefore
        attempts(orderId).single().status shouldBe "READY"
        outboxRows() shouldBe emptyList()
    }

    private fun orderEvents(orderId: Long): Int {
        return orderDatabase
            .sql("SELECT COUNT(*) FROM order_events WHERE order_id = ?")
            .param(orderId)
            .query(Int::class.java)
            .single()
    }

    @Test
    fun `결제창을 떠난 주문은 만료하며 쿠폰을 풀고 재고를 되돌린다`() {
        val productId = product(20_000, stock = 1)
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, productId to 1)
        val prepared = preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = userCouponId,
            ),
        )
        TestClock.advance(Duration.ofMinutes(16))

        expireUnpaidOrdersService() shouldBe 1
        orderStatus(orderId) shouldBe "EXPIRED"
        stock(productId) shouldBe 1
        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"

        confirmPaymentService(
            ConfirmPaymentCommand(
                orderId = orderId,
                userId = 1,
                attemptId = prepared.attemptId!!,
                paymentKey = widget(prepared),
                amount = prepared.amount!!,
            ),
        ).code shouldBe "ATTEMPT_NOT_READY"
        fakeTossPayments.confirmCalls.get() shouldBe 0
    }

    @Test
    fun `예약 직후 만료 배치가 끼어들어도 해제는 한 번만 보낸다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        faultyCouponClient.afterReserve = {
            TestClock.advance(Duration.ofMinutes(16))
            expireUnpaidOrdersService()
        }
        preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = userCouponId,
            ),
        ).code shouldBe "ORDER_EXPIRED"
        outboxRows().map { row -> row.first } shouldBe listOf("release")
        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"
        attempts(orderId).single().status shouldBe "CLOSED"
    }

    @Test
    fun `미결제 만료도 사건을 남겨 알림이 가게 한다`() {
        val orderId = orderOf(1, product(20_000) to 1)
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrdersService()
        relayOrderEventsService()
        eventually {
            inbox(orderId) shouldContainExactly listOf("ORDER_EXPIRED")
        }
        dispatchNotificationsService()
        fakeMessageVendorClient.sent.single().message shouldContain "결제 기한"
    }
}
