package com.commerce.order.product.application

import com.commerce.order.OrderIntegrationTest
import com.commerce.order.product.infra.kafka.PRODUCT_EVENTS_TOPIC
import com.commerce.order.toTimestamp
import com.commerce.support.Containers
import com.commerce.support.TestClock
import com.commerce.support.TopicReader
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Duration
import java.time.Instant

class RelayProductEventsServiceIT : OrderIntegrationTest() {
    @Autowired lateinit var productEventRepository: ProductEventRepository

    @Test
    fun `상품 사건은 상품 ID를 키로 product-events 토픽에 실린다`() {
        TopicReader(Containers.kafka.bootstrapServers, PRODUCT_EVENTS_TOPIC).use { reader ->
            val productId = product(10_000)
            changePrice(
                productId = productId,
                price = 12_000,
            )

            relayProductEventsService() shouldBe 1
            relayProductEventsService() shouldBe 1
            relayProductEventsService() shouldBe 0

            val key = productId.toString()
            val records = reader.recordsOf(key = key, count = 2)
            records
                .map { record -> jacksonObjectMapper().readTree(record.value())["version"].asLong() }
                .shouldContainExactly(1L, 2L)
            records.map { record -> record.partition() }.distinct().size shouldBe 1
            statuses(productId) shouldBe listOf("PUBLISHED", "PUBLISHED")
        }
    }

    @Test
    fun `같은 상품의 앞 사건이 발행되기 전에는 뒤 사건을 집지 않는다`() {
        val productId = product(10_000)
        changePrice(
            productId = productId,
            price = 12_000,
        )
        faultyProductEventPublisher.failNext.set(1)

        relayProductEventsService() shouldBe 1
        statuses(productId) shouldBe listOf("PENDING", "PENDING")
        eventAttempts(productId) shouldBe listOf(1, 0)

        relayProductEventsService() shouldBe 0
        TestClock.advance(Duration.ofSeconds(2))
        relayProductEventsService() shouldBe 1
        statuses(productId) shouldBe listOf("PUBLISHED", "PENDING")
        relayProductEventsService() shouldBe 1
        statuses(productId) shouldBe listOf("PUBLISHED", "PUBLISHED")
    }

    @Test
    fun `다른 상품의 사건은 앞 상품의 발행이 실패해도 계속 나간다`() {
        val firstProductId = product(10_000)
        val secondProductId = product(20_000)
        faultyProductEventPublisher.failNext.set(1)

        relayProductEventsService() shouldBe 2

        statuses(firstProductId) shouldBe listOf("PENDING")
        statuses(secondProductId) shouldBe listOf("PUBLISHED")
    }

    @Test
    fun `임대가 만료된 사건은 다시 집어 보내고 아직 유효한 임대는 건드리지 않는다`() {
        val productId = product(10_000)
        val eventId = eventIds(productId).single()
        lease(
            eventId = eventId,
            until = TestClock.instant().plusSeconds(30),
        )

        relayProductEventsService() shouldBe 0
        statuses(productId) shouldBe listOf("SENDING")

        TestClock.advance(Duration.ofSeconds(31))
        relayProductEventsService() shouldBe 1
        statuses(productId) shouldBe listOf("PUBLISHED")
    }

    @Test
    fun `임대 토큰이 다르면 발행 완료로 기록하지 않는다`() {
        val productId = product(10_000)
        val eventId = eventIds(productId).single()
        lease(
            eventId = eventId,
            until = TestClock.instant().plusSeconds(30),
        )

        productEventRepository.markPublished(
            ids = listOf(eventId),
            token = "stale-token",
        )

        statuses(productId) shouldBe listOf("SENDING")
        productEventRepository.markPublished(
            ids = listOf(eventId),
            token = LEASE_TOKEN,
        )
        statuses(productId) shouldBe listOf("PUBLISHED")
    }

    private fun lease(eventId: Long, until: Instant) {
        orderDatabase
            .sql("UPDATE product_outbox_events SET status = 'SENDING', lease_token = ?, lease_until = ? WHERE id = ?")
            .params(LEASE_TOKEN, until.toTimestamp(), eventId)
            .update()
    }

    private fun eventIds(productId: Long): List<Long> {
        return orderDatabase
            .sql("SELECT id FROM product_outbox_events WHERE product_id = ? ORDER BY id")
            .param(productId)
            .query { resultSet, _ -> resultSet.getLong(1) }
            .list()
    }

    private fun statuses(productId: Long): List<String> {
        return orderDatabase
            .sql("SELECT status FROM product_outbox_events WHERE product_id = ? ORDER BY id")
            .param(productId)
            .query { resultSet, _ -> resultSet.getString(1) }
            .list()
    }

    private fun eventAttempts(productId: Long): List<Int> {
        return orderDatabase
            .sql("SELECT attempts FROM product_outbox_events WHERE product_id = ? ORDER BY id")
            .param(productId)
            .query { resultSet, _ -> resultSet.getInt(1) }
            .list()
    }

    companion object {
        private const val LEASE_TOKEN = "dead-worker-token"
    }
}
