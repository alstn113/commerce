package commerce.order.reconciliation.application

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
import commerce.order.payment.application.*
import commerce.order.payment.application.dto.*
import commerce.order.payment.application.exception.*
import commerce.order.payment.application.port.*
import commerce.order.payment.domain.*
import commerce.order.payment.infra.toss.*
import commerce.order.payment.infra.toss.FakeTossPayments.Fault
import commerce.order.payment.infra.toss.dto.*
import commerce.order.product.application.*
import commerce.order.product.application.port.*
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

class ReconcilePaymentsServiceIT : AbstractIntegrationTest() {
    @Test
    fun `승인 응답을 잃으면 예약을 유지하고 대조로 결제 완료를 확인한다`() {
        val productId = product(20_000)
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, productId to 1)
        pg.inject(Fault.TIMEOUT_AFTER_APPROVE)

        val paid = pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        paid.code shouldBe "PAYMENT_UNKNOWN"
        attempts(orderId).single().status shouldBe "UNKNOWN"
        couponStatus(userCouponId) shouldBe "RESERVED"

        TestClock.advance(Duration.ofMinutes(20))
        expireUnpaidOrders() shouldBe 0
        orderStatus(orderId) shouldBe "PAYING"
        couponStatus(userCouponId) shouldBe "RESERVED"

        reconcilePayments()
        orderStatus(orderId) shouldBe "PAID"
        relayAll()
        couponStatus(userCouponId) shouldBe "USED"
        pg.confirmCalls.get() shouldBe 1
    }

    @Test
    fun `PG에 닿기 전에 끊긴 승인은 같은 멱등키로 다시 보낸다`() {
        val orderId = orderOf(1, product(20_000) to 1)
        pg.inject(Fault.TIMEOUT_BEFORE)
        pay(
            orderId = orderId,
            userId = 1,
        ).code shouldBe "PAYMENT_UNKNOWN"
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePayments()
        orderStatus(orderId) shouldBe "PAID"
    }

    @Test
    fun `PG 조회조차 안 되면 30분 뒤 사람에게 넘기고 쿠폰은 예약 상태로 둔다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        pg.inject(Fault.TIMEOUT_BEFORE)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        ).code shouldBe "PAYMENT_UNKNOWN"
        pg.down = true
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePayments()
        attempts(orderId).single().status shouldBe "UNKNOWN"
        TestClock.advance(Duration.ofMinutes(30))
        reconcilePayments()
        attempts(orderId).single().status shouldBe "MANUAL_REVIEW"
        couponStatus(userCouponId) shouldBe "RESERVED"
    }

    @Test
    fun `인증 10분이 지나도록 승인이 안 닿았으면 최종 실패로 보고 쿠폰을 푼다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        pg.inject(Fault.TIMEOUT_BEFORE)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        ).code shouldBe "PAYMENT_UNKNOWN"
        TestClock.advance(Duration.ofMinutes(11))
        reconcilePayments()
        orderStatus(orderId) shouldBe "PENDING"
        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"
    }

    @Test
    fun `처리 중 응답은 결과 불명으로 보고 같은 키로 다시 보내 승인한다`() {
        val orderId = orderOf(1, product(20_000) to 1)
        pg.inject(Fault.PROCESSING)
        pay(
            orderId = orderId,
            userId = 1,
        ).code shouldBe "PAYMENT_UNKNOWN"
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePayments()
        orderStatus(orderId) shouldBe "PAID"
    }

    @Test
    fun `PG 일시 오류를 카드 거절로 오해해 쿠폰을 풀지 않는다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        pg.inject(Fault.PROVIDER_ERROR)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        ).code shouldBe "PAYMENT_UNKNOWN"
        couponStatus(userCouponId) shouldBe "RESERVED"
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePayments()
        relayAll()
        couponStatus(userCouponId) shouldBe "USED"
    }
}
