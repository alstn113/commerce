package commerce.order.application

import commerce.order.application.*
import commerce.order.application.port.*
import commerce.order.application.dto.*
import commerce.order.application.exception.*
import commerce.order.domain.*
import commerce.order.infra.coupon.*
import commerce.order.infra.coupon.dto.*
import commerce.order.infra.toss.*
import commerce.order.infra.toss.dto.*
import commerce.order.infra.toss.FakeTossPayments.Fault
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
import java.util.concurrent.TimeUnit
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/** 사건 릴레이: 주문별 순서. */
class RelayOrderEventsServiceIT : AbstractIntegrationTest() {

    @Test
    fun `앞 사건 발행이 실패하면 같은 주문의 뒤 사건은 기다리고 다른 주문은 계속 보낸다`() {
        val o1 = orderOf(1, product(20_000) to 1)
        val o2 = orderOf(2, product(20_000) to 1)
        pay(o1, 1)
        cancelOrder(o1, 1, null, "CUSTOMER") // o1: PAID, CANCELED 두 사건
        pay(o2, 2)
        eventFaults.failNext.set(1)             // o1의 PAID 발행만 실패

        relayOrderEvents() shouldBe 2        // o1 PAID(실패) + o2 PAID. o1 CANCELED는 앞 사건이 안 나가서 안 집힘
        eventually { inbox(o2) shouldContainExactly listOf("ORDER_PAID") }
        inbox(o1) shouldBe emptyList()

        TestClock.advance(Duration.ofSeconds(2))
        relayOrderEvents() shouldBe 1        // o1 PAID
        relayOrderEvents() shouldBe 1        // 그다음 o1 CANCELED
        eventually { inbox(o1) shouldContainExactly listOf("ORDER_PAID", "ORDER_CANCELED") }
    }
}
