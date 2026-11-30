package com.commerce.order.outbox.application

import com.commerce.order.FaultyTossPayments.Fault
import com.commerce.order.OrderIntegrationTest
import com.commerce.order.cancel.application.dto.CancelOrderCommand
import com.commerce.order.common.domain.CancelFault
import com.commerce.support.Containers
import com.commerce.support.TestClock
import com.commerce.support.TopicReader
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.StringDeserializer
import org.junit.jupiter.api.Test
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.sql.DriverManager
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class RelayOrderEventsServiceIT : OrderIntegrationTest() {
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

        TopicReader(Containers.kafka.bootstrapServers, ORDER_EVENTS_TOPIC).use { events ->
            relayOrderEventsService() shouldBe 2
            typesOf(events.valuesOf(secondOrderId.toString(), count = 1)) shouldContainExactly listOf("ORDER_PAID")
            events.valuesWithin(firstOrderId.toString(), Duration.ofSeconds(1)) shouldBe emptyList()

            TestClock.advance(Duration.ofSeconds(2))
            relayOrderEventsService() shouldBe 1
            relayOrderEventsService() shouldBe 1
            typesOf(events.valuesOf(firstOrderId.toString(), count = 2)) shouldContainExactlyInAnyOrder
                listOf("ORDER_PAID", "ORDER_CANCELED")
        }
    }

    @Test
    fun `ACK가 오지 않는 사건이 여럿이어도 배치 전체의 대기는 임대보다 짧게 끝나고 모두 재시도로 돌아간다`() {
        (1..SLOW_ACK_EVENTS).forEach { index ->
            val userId = index.toLong()
            pay(
                orderId = orderOf(userId, product(20_000) to 1),
                userId = userId,
            )
        }
        faultyEventPublisher.neverAcknowledgeNext.set(SLOW_ACK_EVENTS)

        val startedAt = System.nanoTime()
        relayOrderEventsService() shouldBe SLOW_ACK_EVENTS
        val waited = Duration.ofNanos(System.nanoTime() - startedAt)

        waited shouldBeLessThan LEASE
        orderDatabase
            .sql("SELECT COUNT(*) FROM order_events WHERE status = 'PENDING' AND attempts = 1")
            .query(Int::class.java)
            .single() shouldBe SLOW_ACK_EVENTS
    }

    @Test
    fun `publish 호출이 늦어 기한이 지나면 남은 사건은 보내지 않고 이미 보낸 사건만 완료로 기록한다`() {
        (1..SLOW_PUBLISH_EVENTS).forEach { index ->
            val userId = index.toLong()
            pay(
                orderId = orderOf(userId, product(20_000) to 1),
                userId = userId,
            )
        }
        faultyEventPublisher.beforePublish = { callNumber ->
            if (callNumber in SLOW_PUBLISH_CALLS) {
                CountDownLatch(1).await(SLOW_PUBLISH_SECONDS, TimeUnit.SECONDS)
            }
        }

        val startedAt = System.nanoTime()
        relayOrderEventsService() shouldBe SLOW_PUBLISH_EVENTS
        val waited = Duration.ofNanos(System.nanoTime() - startedAt)

        waited shouldBeLessThan LEASE
        faultyEventPublisher.publishCalls.get() shouldBe SLOW_PUBLISH_CALLS.last
        orderDatabase
            .sql("SELECT status, attempts FROM order_events ORDER BY id")
            .query { resultSet, _ -> resultSet.getString(1) to resultSet.getInt(2) }
            .list() shouldBe List(SLOW_PUBLISH_CALLS.last) { "PUBLISHED" to 1 } +
            List(SLOW_PUBLISH_EVENTS - SLOW_PUBLISH_CALLS.last) { "PENDING" to 1 }
    }

    private fun typesOf(events: List<String>): List<String> {
        return events.map { event -> jacksonObjectMapper().readTree(event).get("type").asString() }
    }

    companion object {
        private const val ORDER_EVENTS_TOPIC = "order-events"
        private const val SLOW_ACK_EVENTS = 7
        private const val SLOW_PUBLISH_EVENTS = 7
        private const val SLOW_PUBLISH_SECONDS = 3L
        private val SLOW_PUBLISH_CALLS = 2..3
    }
}
