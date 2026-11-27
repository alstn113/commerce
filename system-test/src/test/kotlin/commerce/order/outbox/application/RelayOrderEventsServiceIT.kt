package commerce.order.outbox.application

import commerce.order.cancel.application.dto.CancelOrderCommand
import commerce.order.common.domain.CancelFault
import commerce.order.payment.infra.tosspayments.FakeTossPayments.Fault
import commerce.system.support.AbstractIntegrationTest
import commerce.system.support.FaultyCouponHttp.Mode
import commerce.system.support.TestClock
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

class RelayOrderEventsServiceIT : AbstractIntegrationTest() {
    @Test
    fun `앞 사건 발행이 실패하면 같은 주문의 뒤 사건은 기다리고 다른 주문은 계속 보낸다`() {
        val firstOrderId = orderOf(1, product(20_000) to 1)
        val secondOrderId = orderOf(2, product(20_000) to 1)
        pay(
            orderId = firstOrderId,
            userId = 1,
        )
        cancelOrderService(
            CancelOrderCommand(
                orderId = firstOrderId,
                userId = 1,
                quantities = null,
                fault = CancelFault.CUSTOMER,
            ),
        )
        pay(
            orderId = secondOrderId,
            userId = 2,
        )
        faultyEventPublisher.failNext.set(1)

        relayOrderEventsService() shouldBe 2
        eventually { inbox(secondOrderId) shouldContainExactly listOf("ORDER_PAID") }
        inbox(firstOrderId) shouldBe emptyList()

        TestClock.advance(Duration.ofSeconds(2))
        relayOrderEventsService() shouldBe 1
        relayOrderEventsService() shouldBe 1
        eventually { inbox(firstOrderId) shouldContainExactly listOf("ORDER_PAID", "ORDER_CANCELED") }
    }
}
