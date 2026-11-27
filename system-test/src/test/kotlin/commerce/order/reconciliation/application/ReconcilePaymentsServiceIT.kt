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

/** PG 결과를 모를 때 같은 멱등키로 대조(51 §4-2, 토스 결과 해석). */
class ReconcilePaymentsServiceIT : AbstractIntegrationTest() {

    @Test
    fun `승인 응답을 잃으면 예약을 유지하고 대조로 결제 완료를 확인한다`() {
        val p = product(20_000)
        val c = issued(template(), 1)
        val o = orderOf(1, p to 1)
        pg.inject(Fault.TIMEOUT_AFTER_APPROVE)

        val r = pay(o, 1, c)
        r.code shouldBe "PAYMENT_UNKNOWN"
        attempts(o).single().status shouldBe "UNKNOWN"
        couponStatus(c) shouldBe "RESERVED"

        TestClock.advance(Duration.ofMinutes(20)) // 결제 제한 15분 지남
        expireUnpaidOrders() shouldBe 0          // PAYING이라 0행
        orderStatus(o) shouldBe "PAYING"
        couponStatus(c) shouldBe "RESERVED"       // 결제 진행 중 예약 만료: 쿠폰 서비스는 스스로 풀지 않음

        reconcilePayments()
        orderStatus(o) shouldBe "PAID"
        relayAll()
        couponStatus(c) shouldBe "USED"
        pg.confirmCalls.get() shouldBe 1          // 조회로 끝남, 다시 승인 안 함
    }

    @Test
    fun `PG에 닿기 전에 끊긴 승인은 같은 멱등키로 다시 보낸다`() {
        val o = orderOf(1, product(20_000) to 1)
        pg.inject(Fault.TIMEOUT_BEFORE)
        pay(o, 1).code shouldBe "PAYMENT_UNKNOWN"
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePayments()
        orderStatus(o) shouldBe "PAID"
    }

    @Test
    fun `PG 조회조차 안 되면 30분 뒤 사람에게 넘기고 쿠폰은 예약 상태로 둔다`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        pg.inject(Fault.TIMEOUT_BEFORE)
        pay(o, 1, c).code shouldBe "PAYMENT_UNKNOWN"
        pg.down = true
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePayments()
        attempts(o).single().status shouldBe "UNKNOWN" // 아직 인계 전: 다음 회차에 다시 대조
        TestClock.advance(Duration.ofMinutes(30))
        reconcilePayments()
        attempts(o).single().status shouldBe "MANUAL_REVIEW"
        couponStatus(c) shouldBe "RESERVED"
    }

    @Test
    fun `인증 10분이 지나도록 승인이 안 닿았으면 최종 실패로 보고 쿠폰을 푼다`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        pg.inject(Fault.TIMEOUT_BEFORE)
        pay(o, 1, c).code shouldBe "PAYMENT_UNKNOWN"
        TestClock.advance(Duration.ofMinutes(11))
        reconcilePayments()
        orderStatus(o) shouldBe "PENDING" // 거절과 같은 갈래: 마감 전이면 다시 결제 가능
        relayAll()
        couponStatus(c) shouldBe "ISSUED"
    }

    @Test
    fun `처리 중 응답은 결과 불명으로 보고 같은 키로 다시 보내 승인한다`() {
        val o = orderOf(1, product(20_000) to 1)
        pg.inject(Fault.PROCESSING)
        pay(o, 1).code shouldBe "PAYMENT_UNKNOWN"
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePayments()
        orderStatus(o) shouldBe "PAID"
    }

    @Test
    fun `PG 일시 오류를 카드 거절로 오해해 쿠폰을 풀지 않는다`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        pg.inject(Fault.PROVIDER_ERROR)
        pay(o, 1, c).code shouldBe "PAYMENT_UNKNOWN"
        couponStatus(c) shouldBe "RESERVED"
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePayments()
        relayAll()
        couponStatus(c) shouldBe "USED"
    }
}
