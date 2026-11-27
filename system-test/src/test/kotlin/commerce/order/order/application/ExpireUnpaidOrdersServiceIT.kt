package commerce.order.order.application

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

/** 미결제 만료: PENDING→EXPIRED와 쿠폰 해제. */
class ExpireUnpaidOrdersServiceIT : AbstractIntegrationTest() {

    @Test
    fun `결제창을 떠난 주문은 만료하며 쿠폰을 풀고 재고를 되돌린다`() {
        val p = product(20_000, stock = 1)
        val c = issued(template(), 1)
        val o = orderOf(1, p to 1)
        val prep = preparePayment(o, 1, c)
        TestClock.advance(Duration.ofMinutes(16))

        expireUnpaidOrders() shouldBe 1
        orderStatus(o) shouldBe "EXPIRED"
        stock(p) shouldBe 1
        relayAll()
        couponStatus(c) shouldBe "ISSUED"

        confirmPayment(o, 1, prep.attemptId!!, widget(prep), prep.amount!!).code shouldBe "ATTEMPT_NOT_READY"
        pg.confirmCalls.get() shouldBe 0
    }

    @Test
    fun `예약 직후 만료 배치가 끼어들어도 해제는 한 번만 보낸다`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        couponFaults.afterReserve = {
            TestClock.advance(Duration.ofMinutes(16))
            expireUnpaidOrders()
        }
        preparePayment(o, 1, c).code shouldBe "ORDER_EXPIRED"
        outboxRows().map { it.first } shouldBe listOf("release")
        relayAll()
        couponStatus(c) shouldBe "ISSUED"
        attempts(o).single().status shouldBe "CLOSED"
    }

    @Test
    fun `미결제 만료도 사건을 남겨 알림이 가게 한다`() {
        val o = orderOf(1, product(20_000) to 1)
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrders()
        relayOrderEvents()
        eventually { inbox(o) shouldContainExactly listOf("ORDER_EXPIRED") }
        dispatchNotificationsService()
        fakeMessageSender.sent.single().message shouldContain "결제 기한"
    }
}
