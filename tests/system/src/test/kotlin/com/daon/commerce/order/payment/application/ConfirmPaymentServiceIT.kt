package com.daon.commerce.order.payment.application

import com.daon.commerce.order.payment.application.dto.ConfirmPaymentCommand
import com.daon.commerce.order.payment.application.dto.PreparePaymentCommand
import com.daon.commerce.order.payment.application.exception.AttemptInProgressException
import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.FaultyTossPayments.Fault
import com.daon.commerce.system.support.TestClock
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.StringDeserializer
import org.junit.jupiter.api.Test
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import java.sql.DriverManager
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ConfirmPaymentServiceIT : AbstractIntegrationTest() {
    @Test
    fun `결제 완료 사건에는 승인 시각과 주문한 상품별 수량이 실린다`() {
        val cheapProductId = product(1_000)
        val expensiveProductId = product(20_000)
        val orderId = orderOf(1, expensiveProductId to 2, cheapProductId to 1)
        TestClock.advance(Duration.ofMinutes(5))

        pay(
            orderId = orderId,
            userId = 1,
        ).code shouldBe "PAID"

        val data = orderEventData(orderId = orderId, type = "ORDER_PAID").single()
        data.get("paidAt").asString() shouldBe TestClock.instant().toString()
        approvedAt(orderId) shouldBe TestClock.instant()
        eventItems(data) shouldBe listOf(cheapProductId to 1, expensiveProductId to 2)
    }

    @Test
    fun `승인되면 주문을 결제 완료로 바꾸고 쿠폰 확정을 보낸다`() {
        val productId = product(20_000)
        val userCouponId = issued(
            templateId = template(value = 3_000),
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
        prepared.amount shouldBe 17_000L
        couponStatus(userCouponId) shouldBe "RESERVED"
        orderStatus(orderId) shouldBe "PENDING"

        confirmPaymentService(
            ConfirmPaymentCommand(
                orderId = orderId,
                userId = 1,
                attemptId = prepared.attemptId!!,
                paymentKey = widget(prepared),
                amount = 17_000,
            ),
        ).code shouldBe "PAID"
        couponStatus(userCouponId) shouldBe "RESERVED"
        relayAll()
        couponStatus(userCouponId) shouldBe "USED"
        usageStatus("${prepared.attemptId}_$userCouponId") shouldBe "CONFIRMED"
    }

    @Test
    fun `결제창 금액이 저장한 금액과 다르면 PG를 부르지 않는다`() {
        val orderId = orderOf(1, product(20_000) to 1)
        val prepared = preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = null,
            ),
        )
        confirmPaymentService(
            ConfirmPaymentCommand(
                orderId = orderId,
                userId = 1,
                attemptId = prepared.attemptId!!,
                paymentKey = "pk",
                amount = 100,
            ),
        ).code shouldBe "AMOUNT_TAMPERED"
        fakeTossPayments.confirmCalls.get() shouldBe 0
        orderStatus(orderId) shouldBe "PENDING"
    }

    @Test
    fun `confirm이 두 번 와도 PG 승인은 한 번만 한다`() {
        val orderId = orderOf(1, product(20_000) to 1)
        val prepared = preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = null,
            ),
        )
        val paymentKey = widget(prepared)
        confirmPaymentService(
            ConfirmPaymentCommand(
                orderId = orderId,
                userId = 1,
                attemptId = prepared.attemptId!!,
                paymentKey = paymentKey,
                amount = 20_000,
            ),
        ).code shouldBe "PAID"
        confirmPaymentService(
            ConfirmPaymentCommand(
                orderId = orderId,
                userId = 1,
                attemptId = prepared.attemptId!!,
                paymentKey = paymentKey,
                amount = 20_000,
            ),
        ).code shouldBe "ATTEMPT_NOT_READY"
        fakeTossPayments.confirmCalls.get() shouldBe 1
    }

    @Test
    fun `카드가 거절되면 해제가 확인된 뒤에만 새 시도로 다시 결제하게 한다`() {
        val productId = product(20_000)
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, productId to 1)
        fakeTossPayments.inject(Fault.DECLINE)

        val first = pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        first.code shouldBe "CARD_DECLINED"
        orderStatus(orderId) shouldBe "PENDING"
        shouldThrow<AttemptInProgressException> {
            preparePaymentService(
                PreparePaymentCommand(
                    orderId = orderId,
                    userId = 1,
                    userCouponId = userCouponId,
                ),
            )
        }

        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"
        val second = pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        second.code shouldBe "PAID"
        relayAll()
        usageStatus("${first.attemptId}_$userCouponId") shouldBe "RELEASED"
        usageStatus("${second.attemptId}_$userCouponId") shouldBe "CONFIRMED"
        couponStatus(userCouponId) shouldBe "USED"
    }

    @Test
    fun `결제 제한 시간이 지난 confirm은 결제 중으로 못 바꾸고 PG를 부르지 않는다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        val prepared = preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = userCouponId,
            ),
        )
        TestClock.advance(Duration.ofMinutes(16))

        confirmPaymentService(
            ConfirmPaymentCommand(
                orderId = orderId,
                userId = 1,
                attemptId = prepared.attemptId!!,
                paymentKey = widget(prepared),
                amount = prepared.amount!!,
            ),
        ).code shouldBe "ORDER_EXPIRED"
        fakeTossPayments.confirmCalls.get() shouldBe 0
        expireUnpaidOrdersService() shouldBe 1
        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"
    }
}
