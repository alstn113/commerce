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

/** 결제 준비: 쿠폰 예약(최종 금액 검증·할인 고정)과 예약 결과를 모를 때. */
class PreparePaymentServiceIT : AbstractIntegrationTest() {

    @Test
    fun `최소 주문 금액에 못 미치면 예약을 거부하고 시도를 닫는다`() {
        val p = product(9_000)
        val c = issued(template(min = 10_000), 1)
        val o = orderOf(1, p to 1)
        preparePayment(o, 1, c).code shouldBe "MIN_ORDER_AMOUNT_NOT_MET"
        couponStatus(c) shouldBe "ISSUED"
        attempts(o).single().status shouldBe "CLOSED" // 예약 안 된 시도는 바로 닫혀서 쿠폰 없이 다시 결제 가능
        pay(o, 1).code shouldBe "PAID"
    }

    @Test
    fun `정률 쿠폰은 최대 할인 금액까지만 할인한다`() {
        val p = product(100_000)
        val c = issued(template(type = "RATE", value = 10, maxDiscount = 5_000), 1)
        val o = orderOf(1, p to 1)
        preparePayment(o, 1, c).amount shouldBe 95_000L
    }

    @Test
    fun `만료된 쿠폰은 예약을 거부한다`() {
        val p = product(20_000)
        val c = issued(template(validDays = 1), 1)
        TestClock.advance(Duration.ofDays(2))
        val o = orderOf(1, p to 1)
        preparePayment(o, 1, c).code shouldBe "COUPON_EXPIRED"
    }

    @Test
    fun `같은 쿠폰을 두 결제 시도가 동시에 예약하면 하나만 성공한다`() {
        // 사용자당 결제 대기 주문이 하나라 주문 서비스에서는 생기기 어렵지만, 쿠폰 서비스는 그와 무관하게 보장해야 합니다.
        val c = issued(template(), 1)
        val codes = concurrently(2) { i ->
            coupon.post("/internal/coupons/$c/reserve",
                mapOf("orderId" to 100 + i, "paymentAttemptId" to "attempt-$i", "userId" to 1, "finalOrderAmount" to 20_000))
                .let { if (it.ok) "OK" else it.body["code"] }
        }
        codes shouldContainExactlyInAnyOrder listOf("OK", "COUPON_HELD")
        couponStatus(c) shouldBe "RESERVED"
    }

    @Test
    fun `같은 쿠폰 예약은 쿠폰 행 잠금 뒤에 실제로 줄을 서고 앞 예약이 커밋되면 거부된다`() {
        val c = issued(template(), 1)
        DriverManager.getConnection(Env.url("coupon_db"), "root", "root").use { holder ->
            holder.autoCommit = false
            // 다른 주문의 예약이 쿠폰 행을 바꾸는 중(커밋 전)
            holder.createStatement().executeUpdate("UPDATE user_coupons SET status = 'RESERVED', holder_attempt_id = 'other' WHERE id = $c")

            val o = orderOf(1, product(20_000) to 1)
            val preparing = CompletableFuture.supplyAsync { preparePayment(o, 1, c) }
            eventually(10_000) { lockWaiters("user_coupons") shouldBeGreaterThan 0 }
            preparing.isDone shouldBe false

            holder.commit()
            preparing.get(10, TimeUnit.SECONDS).code shouldBe "COUPON_HELD"
        }
    }

    @Test
    fun `쿠폰 서비스가 응답하지 않으면 결제로 가지 않고 해제 확인 뒤 쿠폰 없이 결제하게 한다`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        couponFaults.fail("/reserve", Mode.FAIL_BEFORE)
        preparePayment(o, 1, c).code shouldBe "COUPON_UNAVAILABLE"
        pg.confirmCalls.get() shouldBe 0
        relayAll()
        pay(o, 1).code shouldBe "PAID"
    }

    @Test
    fun `예약 응답을 잃어도 같은 usageId의 해제로 쿠폰을 푼다`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        couponFaults.fail("/reserve", Mode.LOSE_RESPONSE) // 쿠폰 서비스는 예약했는데 주문 서비스는 모름
        preparePayment(o, 1, c).code shouldBe "COUPON_UNAVAILABLE"
        couponStatus(c) shouldBe "RESERVED"
        relayAll()
        couponStatus(c) shouldBe "ISSUED"
    }

    @Test
    fun `해제가 먼저 도착한 시도의 늦은 예약은 묘비 때문에 거부된다`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        couponFaults.fail("/reserve", Mode.FAIL_BEFORE) // 예약 요청이 길 위에서 늦어지는 상황
        val r = preparePayment(o, 1, c)
        relayAll() // 해제가 먼저 도착 → 묘비
        usageStatus("${r.attemptId}_$c") shouldBe "RELEASED"

        val late = coupon.post(
            "/internal/coupons/$c/reserve",
            mapOf("orderId" to o, "paymentAttemptId" to r.attemptId, "userId" to 1, "finalOrderAmount" to 20_000),
        )
        late.status shouldBe 409
        late.body["code"] shouldBe "USAGE_CLOSED"
        couponStatus(c) shouldBe "ISSUED"
    }

    @Test
    fun `할인이 주문 금액 전부면 0원 결제로 보내지 않고 쿠폰을 풀어 준다`() {
        val c = issued(template(value = 20_000, min = 0), 1)
        val o = orderOf(1, product(20_000) to 1)
        preparePayment(o, 1, c).code shouldBe "AMOUNT_TOO_SMALL"
        relayAll()
        couponStatus(c) shouldBe "ISSUED"
    }
}
