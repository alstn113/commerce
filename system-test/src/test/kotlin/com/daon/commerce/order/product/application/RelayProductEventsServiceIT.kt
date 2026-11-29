package com.daon.commerce.order.product.application

import com.daon.commerce.order.outbox.application.LEASE
import com.daon.commerce.order.product.application.port.ProductEventRepository
import com.daon.commerce.order.product.infra.kafka.PRODUCT_EVENTS_TOPIC
import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.Env
import com.daon.commerce.system.support.MessageSignature
import com.daon.commerce.system.support.TestClock
import com.daon.commerce.system.support.TopicReader
import com.daon.commerce.system.support.toTimestamp
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class RelayProductEventsServiceIT : AbstractIntegrationTest() {
    @Autowired lateinit var productEventRepository: ProductEventRepository

    @Test
    fun `상품 사건은 서명 헤더와 함께 상품 ID를 키로 product-events 토픽에 실린다`() {
        TopicReader(PRODUCT_EVENTS_TOPIC).use { reader ->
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
            records.map { record -> jacksonObjectMapper().readTree(record.value())["version"].asLong() }
                .shouldContainExactly(1L, 2L)
            records.map { record -> record.partition() }.distinct().size shouldBe 1
            records.forEach { record ->
                val signature = String(record.headers().lastHeader(MessageSignature.HEADER).value(), Charsets.UTF_8)
                signature shouldBe MessageSignature.of(
                    secret = Env.internalServiceToken,
                    topic = PRODUCT_EVENTS_TOPIC,
                    key = key,
                    value = record.value(),
                )
            }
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

    @Test
    fun `ACK가 오지 않는 사건이 여럿이어도 배치 전체의 대기는 임대보다 짧게 끝나고 모두 재시도로 돌아간다`() {
        val productIds = (1..SLOW_ACK_EVENTS).map { product(10_000) }
        faultyProductEventPublisher.neverAcknowledgeNext.set(SLOW_ACK_EVENTS)

        val startedAt = System.nanoTime()
        relayProductEventsService() shouldBe SLOW_ACK_EVENTS
        val waited = Duration.ofNanos(System.nanoTime() - startedAt)

        waited shouldBeLessThan LEASE
        productIds.forEach { productId ->
            statuses(productId) shouldBe listOf("PENDING")
            eventAttempts(productId) shouldBe listOf(1)
        }
    }

    @Test
    fun `publish 호출이 늦어 기한이 지나면 남은 사건은 보내지 않고 이미 보낸 사건만 완료로 기록한다`() {
        val productIds = (1..SLOW_PUBLISH_EVENTS).map { product(10_000) }
        faultyProductEventPublisher.beforePublish = { callNumber ->
            if (callNumber in SLOW_PUBLISH_CALLS) {
                CountDownLatch(1).await(SLOW_PUBLISH_SECONDS, TimeUnit.SECONDS)
            }
        }

        val startedAt = System.nanoTime()
        relayProductEventsService() shouldBe SLOW_PUBLISH_EVENTS
        val waited = Duration.ofNanos(System.nanoTime() - startedAt)

        waited shouldBeLessThan LEASE
        faultyProductEventPublisher.publishCalls.get() shouldBe SLOW_PUBLISH_CALLS.last
        val (sent, skipped) = productIds.withIndex().partition { (index, _) -> index < SLOW_PUBLISH_CALLS.last }
        sent.forEach { (_, productId) -> statuses(productId) shouldBe listOf("PUBLISHED") }
        skipped.forEach { (_, productId) ->
            statuses(productId) shouldBe listOf("PENDING")
            eventAttempts(productId) shouldBe listOf(1)
        }
    }

    private fun lease(eventId: Long, until: Instant) {
        orderDatabase
            .sql("UPDATE product_events SET status = 'SENDING', lease_token = ?, lease_until = ? WHERE id = ?")
            .params(LEASE_TOKEN, until.toTimestamp(), eventId)
            .update()
    }

    private fun eventIds(productId: Long): List<Long> {
        return orderDatabase
            .sql("SELECT id FROM product_events WHERE product_id = ? ORDER BY id")
            .param(productId)
            .query { resultSet, _ -> resultSet.getLong(1) }
            .list()
    }

    private fun statuses(productId: Long): List<String> {
        return orderDatabase
            .sql("SELECT status FROM product_events WHERE product_id = ? ORDER BY id")
            .param(productId)
            .query { resultSet, _ -> resultSet.getString(1) }
            .list()
    }

    private fun eventAttempts(productId: Long): List<Int> {
        return orderDatabase
            .sql("SELECT attempts FROM product_events WHERE product_id = ? ORDER BY id")
            .param(productId)
            .query { resultSet, _ -> resultSet.getInt(1) }
            .list()
    }

    companion object {
        private const val LEASE_TOKEN = "dead-worker-token"
        private const val SLOW_ACK_EVENTS = 7
        private const val SLOW_PUBLISH_EVENTS = 7
        private const val SLOW_PUBLISH_SECONDS = 3L
        private val SLOW_PUBLISH_CALLS = 2..3
    }
}
