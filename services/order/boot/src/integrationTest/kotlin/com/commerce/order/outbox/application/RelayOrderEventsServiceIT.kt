package com.commerce.order.outbox.application

import com.commerce.order.OrderIntegrationTest
import com.commerce.order.cancel.application.dto.CancelOrderCommand
import com.commerce.order.common.domain.CancelFault
import com.commerce.support.Containers
import com.commerce.support.TestClock
import com.commerce.support.TopicReader
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Duration
import java.util.UUID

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
                idempotencyKey = UUID.randomUUID().toString(),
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
            attemptsOf(firstOrderId) shouldBe listOf(1, 0)

            TestClock.advance(Duration.ofSeconds(2))
            relayOrderEventsService() shouldBe 1
            relayOrderEventsService() shouldBe 1
            typesOf(events.valuesOf(firstOrderId.toString(), count = 2)) shouldContainExactlyInAnyOrder
                listOf("ORDER_PAID", "ORDER_CANCELED")
        }
    }

    private fun attemptsOf(orderId: Long): List<Int> {
        return orderDatabase
            .sql("SELECT attempts FROM order_outbox_events WHERE order_id = ? ORDER BY id")
            .param(orderId)
            .query { resultSet, _ -> resultSet.getInt(1) }
            .list()
    }

    private fun typesOf(events: List<String>): List<String> {
        return events.map { event -> jacksonObjectMapper().readTree(event).get("type").asString() }
    }

    companion object {
        private const val ORDER_EVENTS_TOPIC = "order-events"
    }
}
