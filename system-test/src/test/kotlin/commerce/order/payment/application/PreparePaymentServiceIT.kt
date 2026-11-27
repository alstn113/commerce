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

class PreparePaymentServiceIT : AbstractIntegrationTest() {
    @Test
    fun `최소 주문 금액에 못 미치면 예약을 거부하고 시도를 닫는다`() {
        val productId = product(9_000)
        val userCouponId = issued(
            templateId = template(min = 10_000),
            userId = 1,
        )
        val orderId = orderOf(1, productId to 1)
        preparePayment(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        ).code shouldBe "MIN_ORDER_AMOUNT_NOT_MET"
        couponStatus(userCouponId) shouldBe "ISSUED"
        attempts(orderId).single().status shouldBe "CLOSED"
        pay(
            orderId = orderId,
            userId = 1,
        ).code shouldBe "PAID"
    }

    @Test
    fun `정률 쿠폰은 최대 할인 금액까지만 할인한다`() {
        val productId = product(100_000)
        val rateTemplateId = template(
            type = "RATE",
            value = 10,
            maxDiscount = 5_000,
        )
        val userCouponId = issued(
            templateId = rateTemplateId,
            userId = 1,
        )
        val orderId = orderOf(1, productId to 1)
        preparePayment(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        ).amount shouldBe 95_000L
    }

    @Test
    fun `만료된 쿠폰은 예약을 거부한다`() {
        val productId = product(20_000)
        val userCouponId = issued(
            templateId = template(validDays = 1),
            userId = 1,
        )
        TestClock.advance(Duration.ofDays(2))
        val orderId = orderOf(1, productId to 1)
        preparePayment(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        ).code shouldBe "COUPON_EXPIRED"
    }

    @Test
    fun `같은 쿠폰을 두 결제 시도가 동시에 예약하면 하나만 성공한다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val codes = concurrently(2) { index ->
            val response = coupon.post(
                "/internal/coupons/$userCouponId/reserve",
                mapOf(
                    "orderId" to 100 + index,
                    "paymentAttemptId" to "attempt-$index",
                    "userId" to 1,
                    "finalOrderAmount" to 20_000,
                ),
            )
            if (response.isOk) {
                "OK"
            } else {
                response.body["code"]
            }
        }
        codes shouldContainExactlyInAnyOrder listOf("OK", "COUPON_HELD")
        couponStatus(userCouponId) shouldBe "RESERVED"
    }

    @Test
    fun `같은 쿠폰 예약은 쿠폰 행 잠금 뒤에 실제로 줄을 서고 앞 예약이 커밋되면 거부된다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        DriverManager.getConnection(Env.url("coupon_db"), "root", "root").use { holder ->
            holder.autoCommit = false
            holder
                .createStatement()
                .executeUpdate(
                    "UPDATE user_coupons SET status = 'RESERVED', holder_attempt_id = 'other' WHERE id = $userCouponId",
                )

            val orderId = orderOf(1, product(20_000) to 1)
            val preparing = CompletableFuture.supplyAsync {
                preparePayment(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
            }
            eventually(10_000) { lockWaiters("user_coupons") shouldBeGreaterThan 0 }
            preparing.isDone shouldBe false

            holder.commit()
            preparing.get(10, TimeUnit.SECONDS).code shouldBe "COUPON_HELD"
        }
    }

    @Test
    fun `쿠폰 서비스가 응답하지 않으면 결제로 가지 않고 해제 확인 뒤 쿠폰 없이 결제하게 한다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        couponFaults.fail("/reserve", Mode.FAIL_BEFORE)
        preparePayment(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        ).code shouldBe "COUPON_UNAVAILABLE"
        pg.confirmCalls.get() shouldBe 0
        relayAll()
        pay(
            orderId = orderId,
            userId = 1,
        ).code shouldBe "PAID"
    }

    @Test
    fun `예약 응답을 잃어도 같은 usageId의 해제로 쿠폰을 푼다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        couponFaults.fail("/reserve", Mode.LOSE_RESPONSE)
        preparePayment(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        ).code shouldBe "COUPON_UNAVAILABLE"
        couponStatus(userCouponId) shouldBe "RESERVED"
        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"
    }

    @Test
    fun `해제가 먼저 도착한 시도의 늦은 예약은 묘비 때문에 거부된다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        couponFaults.fail("/reserve", Mode.FAIL_BEFORE)
        val prepared = preparePayment(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        relayAll()
        usageStatus("${prepared.attemptId}_$userCouponId") shouldBe "RELEASED"

        val late = coupon.post(
            "/internal/coupons/$userCouponId/reserve",
            mapOf(
                "orderId" to orderId,
                "paymentAttemptId" to prepared.attemptId,
                "userId" to 1,
                "finalOrderAmount" to 20_000,
            ),
        )
        late.status shouldBe 409
        late.body["code"] shouldBe "USAGE_CLOSED"
        couponStatus(userCouponId) shouldBe "ISSUED"
    }

    @Test
    fun `할인이 주문 금액 전부면 0원 결제로 보내지 않고 쿠폰을 풀어 준다`() {
        val userCouponId = issued(
            templateId = template(value = 20_000, min = 0),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        preparePayment(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        ).code shouldBe "AMOUNT_TOO_SMALL"
        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"
    }
}
