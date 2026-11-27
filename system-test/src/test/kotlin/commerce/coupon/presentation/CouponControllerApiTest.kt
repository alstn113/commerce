package commerce.coupon.presentation

import commerce.order.cancel.application.*
import commerce.order.cancel.domain.*
import commerce.order.cart.application.*
import commerce.order.order.application.*
import commerce.order.order.domain.*
import commerce.order.outbox.application.*
import commerce.order.outbox.domain.*
import commerce.order.outbox.infra.coupon.*
import commerce.order.payment.application.*
import commerce.order.payment.domain.*
import commerce.order.payment.infra.toss.*
import commerce.order.payment.infra.toss.FakeTossPayments.Fault
import commerce.order.product.application.*
import commerce.order.reconciliation.application.*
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

/** 쿠폰 서비스 내부 API 하나(명령 기록·묘비)를 HTTP로. */
class CouponControllerApiTest : AbstractApiTest() {

    @Test
    fun `같은 명령을 다시 보내면 저장된 응답을 주고 같은 순번에 다른 본문이면 422를 준다`() {
        val c = issued(template(), 1)
        val body = mapOf("orderId" to 1, "paymentAttemptId" to "a1", "userId" to 1, "finalOrderAmount" to 20_000)
        val first = coupon.post("/internal/coupons/$c/reserve", body)
        val again = coupon.post("/internal/coupons/$c/reserve", body)
        again.status shouldBe 200
        again.body["discountAmount"] shouldBe first.body["discountAmount"]
        again.body["replayed"] shouldBe true
        coupon.post("/internal/coupons/$c/reserve", body + ("finalOrderAmount" to 30_000)).body["code"] shouldBe "IDEMPOTENCY_MISMATCH"

        val usage = first.body["usageId"]
        coupon.post("/internal/usages/$usage/confirm", mapOf("discountAmount" to 3000, "seq" to 2)).status shouldBe 200
        coupon.post("/internal/usages/$usage/confirm", mapOf("discountAmount" to 3000, "seq" to 2)).body["replayed"] shouldBe true
        couponStatus(c) shouldBe "USED"
    }

    @Test
    fun `규칙과 다른 표기의 usageId로 온 해제는 거부한다`() {
        val c = issued(template(), 1)
        coupon.post("/internal/usages/a_0$c/release", mapOf("reason" to "PAYMENT_FAILED", "seq" to 3)).status shouldBe 400
        coupon.post("/internal/usages/a_$c/release", mapOf("reason" to "PAYMENT_FAILED", "seq" to 3)).body["tombstone"] shouldBe true
    }
}
