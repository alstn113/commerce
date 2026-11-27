package commerce.order.cancel.application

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

/** 확정 거절(51 §4-3): 이행 보류 → 승인 취소 → 해제. */
class CancelHeldOrdersServiceIT : AbstractIntegrationTest() {

    @Test
    fun `쿠폰 확정이 거절된 주문은 승인을 취소하고 쿠폰을 푼다`() {
        val p = product(20_000, stock = 5)
        val c = issued(template(), 1)
        val o = orderOf(1, p to 1)
        val r = pay(o, 1, c)
        // 주문 서비스 버그 흉내: outbox에 예약 때와 다른 할인액이 실림
        db.sql("UPDATE outbox SET payload = '{\"discountAmount\":2999,\"seq\":2}' WHERE command = 'confirm'").update()
        relayAll()
        orderStatus(o) shouldBe "HOLD"
        usageStatus("${r.attemptId}_$c") shouldBe "CONFIRM_REJECTED"

        cancelHeldOrders()
        orderStatus(o) shouldBe "CANCELED"
        pg.canceledAmount(r.attemptId!!) shouldBe 17_000L
        relayAll()
        usageStatus("${r.attemptId}_$c") shouldBe "RELEASED"
        couponStatus(c) shouldBe "ISSUED"
        db.sql("SELECT stock FROM products WHERE id = ?").param(p).query(Int::class.java).single() shouldBe 5
    }

    @Test
    fun `일부 취소된 주문이 보류되면 남은 금액만 승인 취소한다`() {
        val c = issued(template(value = 3_000), 1)
        val o = orderOf(1, product(10_000) to 2)
        couponFaults.fail("/confirm", Mode.FAIL_BEFORE)
        val r = pay(o, 1, c)
        relayAll() // confirm 일시 실패
        val item = units(o).first().itemId
        val refunded = cancelOrder(o, 1, mapOf(item to 1), "CUSTOMER")
        db.sql("UPDATE outbox SET payload = '{\"discountAmount\":1,\"seq\":2}' WHERE command = 'confirm'").update()
        TestClock.advance(Duration.ofMinutes(1))
        relayAll()
        orderStatus(o) shouldBe "HOLD"

        cancelHeldOrders()
        orderStatus(o) shouldBe "CANCELED"
        pg.canceledAmount(r.attemptId!!) shouldBe 17_000L
        refunded shouldBe 8_500L
    }

    @Test
    fun `다른 경로가 이미 전액 취소한 결제는 보류 취소가 성공으로 보고 주문을 닫는다`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        val r = pay(o, 1, c)
        db.sql("UPDATE outbox SET payload = '{\"discountAmount\":1,\"seq\":2}' WHERE command = 'confirm'").update()
        relayAll()
        orderStatus(o) shouldBe "HOLD"
        pg.cancel(paymentKey(r.attemptId!!), "운영자 수동 취소", 17_000, "manual:1") // 운영자가 먼저 전액 취소
        cancelHeldOrders()
        orderStatus(o) shouldBe "CANCELED"
        pg.canceledAmount(r.attemptId!!) shouldBe 17_000L
    }
}
