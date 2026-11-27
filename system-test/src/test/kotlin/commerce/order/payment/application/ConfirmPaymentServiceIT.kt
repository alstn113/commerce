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

/** 결제 승인: 금액 대조 → PENDING→PAYING 조건부 전이 → PG. */
class ConfirmPaymentServiceIT : AbstractIntegrationTest() {

    @Test
    fun `승인되면 주문을 결제 완료로 바꾸고 쿠폰 확정을 보낸다`() {
        val p = product(20_000)
        val c = issued(template(value = 3_000), 1)
        val o = orderOf(1, p to 1)

        val prep = preparePayment(o, 1, c)
        prep.amount shouldBe 17_000L
        couponStatus(c) shouldBe "RESERVED"
        orderStatus(o) shouldBe "PENDING" // 결제창에 있는 동안은 아직 PENDING

        confirmPayment(o, 1, prep.attemptId!!, widget(prep), 17_000).code shouldBe "PAID"
        couponStatus(c) shouldBe "RESERVED" // 확정은 outbox가 보냄
        relayAll()
        couponStatus(c) shouldBe "USED"
        usageStatus("${prep.attemptId}_$c") shouldBe "CONFIRMED"
    }

    @Test
    fun `결제창 금액이 저장한 금액과 다르면 PG를 부르지 않는다`() {
        val o = orderOf(1, product(20_000) to 1)
        val prep = preparePayment(o, 1, null)
        confirmPayment(o, 1, prep.attemptId!!, "pk", 100).code shouldBe "AMOUNT_TAMPERED"
        pg.confirmCalls.get() shouldBe 0
        orderStatus(o) shouldBe "PENDING"
    }

    @Test
    fun `confirm이 두 번 와도 PG 승인은 한 번만 한다`() {
        val o = orderOf(1, product(20_000) to 1)
        val prep = preparePayment(o, 1, null)
        val key = widget(prep)
        confirmPayment(o, 1, prep.attemptId!!, key, 20_000).code shouldBe "PAID"
        confirmPayment(o, 1, prep.attemptId!!, key, 20_000).code shouldBe "ATTEMPT_NOT_READY"
        pg.confirmCalls.get() shouldBe 1
    }

    @Test
    fun `카드가 거절되면 해제가 확인된 뒤에만 새 시도로 다시 결제하게 한다`() {
        val p = product(20_000)
        val c = issued(template(), 1)
        val o = orderOf(1, p to 1)
        pg.inject(Fault.DECLINE)

        val first = pay(o, 1, c)
        first.code shouldBe "CARD_DECLINED"
        orderStatus(o) shouldBe "PENDING"
        shouldThrow<AttemptInProgressException> { preparePayment(o, 1, c) } // 이전 시도의 해제가 확정되기 전에는 새 시도 없음

        relayAll()
        couponStatus(c) shouldBe "ISSUED"
        val second = pay(o, 1, c)
        second.code shouldBe "PAID"
        relayAll()
        usageStatus("${first.attemptId}_$c") shouldBe "RELEASED"
        usageStatus("${second.attemptId}_$c") shouldBe "CONFIRMED"
        couponStatus(c) shouldBe "USED"
    }

    @Test
    fun `결제 제한 시간이 지난 confirm은 결제 중으로 못 바꾸고 PG를 부르지 않는다`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        val prep = preparePayment(o, 1, c)
        TestClock.advance(Duration.ofMinutes(16)) // 배치는 아직 안 돎

        confirmPayment(o, 1, prep.attemptId!!, widget(prep), prep.amount!!).code shouldBe "ORDER_EXPIRED"
        pg.confirmCalls.get() shouldBe 0
        expireUnpaidOrders() shouldBe 1
        relayAll()
        couponStatus(c) shouldBe "ISSUED"
    }
}
