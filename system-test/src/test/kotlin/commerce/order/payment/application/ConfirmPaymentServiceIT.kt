package commerce.order.payment.application

import commerce.order.cancel.application.*
import commerce.order.cancel.application.dto.*
import commerce.order.cancel.application.exception.*
import commerce.order.cancel.application.port.*
import commerce.order.cancel.domain.*
import commerce.order.cart.application.*
import commerce.order.cart.application.dto.*
import commerce.order.cart.application.port.*
import commerce.order.common.application.exception.*
import commerce.order.common.application.port.*
import commerce.order.order.application.*
import commerce.order.order.application.dto.*
import commerce.order.order.application.exception.*
import commerce.order.order.application.port.*
import commerce.order.order.domain.*
import commerce.order.outbox.application.*
import commerce.order.outbox.application.dto.*
import commerce.order.outbox.application.port.*
import commerce.order.outbox.domain.*
import commerce.order.outbox.infra.coupon.*
import commerce.order.outbox.infra.coupon.dto.*
import commerce.order.payment.application.dto.*
import commerce.order.payment.application.exception.*
import commerce.order.payment.application.port.*
import commerce.order.payment.domain.*
import commerce.order.payment.infra.toss.*
import commerce.order.payment.infra.toss.FakeTossPayments.Fault
import commerce.order.payment.infra.toss.dto.*
import commerce.order.product.application.*
import commerce.order.product.application.port.*
import commerce.order.reconciliation.application.*
import commerce.order.reconciliation.application.dto.*
import commerce.order.reconciliation.application.port.*
import commerce.order.reconciliation.domain.*
import commerce.system.support.*
import commerce.system.support.FaultyCouponHttp.Mode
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
    fun `승인되면 주문을 결제 완료로 바꾸고 쿠폰 확정을 보낸다`() {
        val productId = product(20_000)
        val userCouponId = issued(
            templateId = template(value = 3_000),
            userId = 1,
        )
        val orderId = orderOf(1, productId to 1)

        val prepared = preparePayment(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        prepared.amount shouldBe 17_000L
        couponStatus(userCouponId) shouldBe "RESERVED"
        orderStatus(orderId) shouldBe "PENDING"

        confirmPayment(
            orderId = orderId,
            userId = 1,
            attemptId = prepared.attemptId!!,
            paymentKey = widget(prepared),
            amount = 17_000,
        ).code shouldBe "PAID"
        couponStatus(userCouponId) shouldBe "RESERVED"
        relayAll()
        couponStatus(userCouponId) shouldBe "USED"
        usageStatus("${prepared.attemptId}_$userCouponId") shouldBe "CONFIRMED"
    }

    @Test
    fun `결제창 금액이 저장한 금액과 다르면 PG를 부르지 않는다`() {
        val orderId = orderOf(1, product(20_000) to 1)
        val prepared = preparePayment(
            orderId = orderId,
            userId = 1,
            userCouponId = null,
        )
        confirmPayment(
            orderId = orderId,
            userId = 1,
            attemptId = prepared.attemptId!!,
            paymentKey = "pk",
            amount = 100,
        ).code shouldBe "AMOUNT_TAMPERED"
        pg.confirmCalls.get() shouldBe 0
        orderStatus(orderId) shouldBe "PENDING"
    }

    @Test
    fun `confirm이 두 번 와도 PG 승인은 한 번만 한다`() {
        val orderId = orderOf(1, product(20_000) to 1)
        val prepared = preparePayment(
            orderId = orderId,
            userId = 1,
            userCouponId = null,
        )
        val paymentKey = widget(prepared)
        confirmPayment(
            orderId = orderId,
            userId = 1,
            attemptId = prepared.attemptId!!,
            paymentKey = paymentKey,
            amount = 20_000,
        ).code shouldBe "PAID"
        confirmPayment(
            orderId = orderId,
            userId = 1,
            attemptId = prepared.attemptId!!,
            paymentKey = paymentKey,
            amount = 20_000,
        ).code shouldBe "ATTEMPT_NOT_READY"
        pg.confirmCalls.get() shouldBe 1
    }

    @Test
    fun `카드가 거절되면 해제가 확인된 뒤에만 새 시도로 다시 결제하게 한다`() {
        val productId = product(20_000)
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, productId to 1)
        pg.inject(Fault.DECLINE)

        val first = pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        first.code shouldBe "CARD_DECLINED"
        orderStatus(orderId) shouldBe "PENDING"
        shouldThrow<AttemptInProgressException> {
            preparePayment(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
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
        val prepared = preparePayment(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        TestClock.advance(Duration.ofMinutes(16))

        confirmPayment(
            orderId = orderId,
            userId = 1,
            attemptId = prepared.attemptId!!,
            paymentKey = widget(prepared),
            amount = prepared.amount!!,
        ).code shouldBe "ORDER_EXPIRED"
        pg.confirmCalls.get() shouldBe 0
        expireUnpaidOrders() shouldBe 1
        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"
    }
}
