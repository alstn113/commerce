package com.commerce.catalog.ranking.presentation.consumer

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.commerce.catalog.CatalogIntegrationTest
import com.commerce.catalog.config.RankingKafkaConfig
import com.commerce.support.Contracts
import com.commerce.support.KafkaSupport
import com.commerce.support.TestClock
import com.commerce.support.eventually
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldMatch
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import tools.jackson.databind.node.ObjectNode
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Duration
import java.util.UUID

class RankingConsumerIT : CatalogIntegrationTest() {
    private val objectMapper = jacksonObjectMapper()

    @Test
    fun `결제 사건은 품목별로 점수를 올리고 부분 취소와 전체 취소는 줄인다`() {
        send("ORDER_PAID")
        eventually { scores() shouldBe mapOf(101L to 2L, 205L to 1L) }

        send("ORDER_PARTIALLY_CANCELED")
        eventually { scores() shouldBe mapOf(205L to 1L) }

        send("ORDER_CANCELED")
        eventually { scores().isEmpty() shouldBe true }
    }

    @Test
    fun `같은 사건을 다시 보내도 점수는 한 번만 오른다`() {
        val eventId = UUID.randomUUID().toString()

        send("ORDER_PAID", eventId = eventId)
        send("ORDER_PAID", eventId = eventId)
        send("ORDER_PAID", eventId = eventId)
        awaitProcessed()

        scores().minus(SENTINEL_PRODUCT) shouldBe mapOf(101L to 2L, 205L to 1L)
    }

    @Test
    fun `옛 형태 사건과 결제 시각이 모르는 사건과 품목이 생략된 사건은 반영하지 않고 건너뛴다`() {
        topicReader(RankingKafkaConfig.ORDER_EVENTS_DEAD_LETTER_TOPIC).use { deadLetters ->
            send("legacy/ORDER_PAID")
            send("legacy/ORDER_CANCELED")
            send("ORDER_CANCELED-paid-at-unknown")
            send("ORDER_PAID-items-omitted")
            awaitProcessed()

            scores().minus(SENTINEL_PRODUCT).isEmpty() shouldBe true
            deadLetters.valuesWithin(ORDER_KEY, Duration.ofMillis(300)) shouldHaveSize 0
        }
    }

    @Test
    fun `판매와 상관없는 사건은 건너뛴다`() {
        send("ORDER_EXPIRED")
        send("PAYMENT_FAILED")
        send("COUPON_COMPENSATED")
        awaitProcessed()

        scores().minus(SENTINEL_PRODUCT).isEmpty() shouldBe true
    }

    @Test
    fun `수량이 범위를 벗어나거나 상품 ID가 0 이하인 사건은 DLT로 가고 점수는 변하지 않는다`() {
        topicReader(RankingKafkaConfig.ORDER_EVENTS_DEAD_LETTER_TOPIC).use { deadLetters ->
            send("ORDER_PAID") { item -> item.put("quantity", 0) }
            send("ORDER_PAID") { item -> item.put("productId", 0) }
            send("ORDER_PAID") { item -> item.put("quantity", 100_001) }

            deadLetters.recordsOf(ORDER_KEY, 3) shouldHaveSize 3
        }
        awaitProcessed()
        scores().minus(SENTINEL_PRODUCT).isEmpty() shouldBe true
    }

    @Test
    fun `결제 시각이 허용 범위를 넘어 미래인 사건은 DLT로 가고 허용 범위 안이면 현재 버킷에 반영한다`() {
        topicReader(RankingKafkaConfig.ORDER_EVENTS_DEAD_LETTER_TOPIC).use { deadLetters ->
            send("ORDER_PAID", paidAt = TestClock.instant().plus(Duration.ofMinutes(10)).toString())

            deadLetters.recordsOf(ORDER_KEY, 1) shouldHaveSize 1
        }

        send("ORDER_PAID", paidAt = TestClock.instant().plus(Duration.ofMinutes(4)).toString())

        eventually { bucketScores(currentBucket()) shouldBe mapOf(101L to 2L, 205L to 1L) }
    }

    @Test
    fun `지원하지 않는 schemaVersion의 사건은 DLT로 가고 점수는 변하지 않는다`() {
        topicReader(RankingKafkaConfig.ORDER_EVENTS_DEAD_LETTER_TOPIC).use { deadLetters ->
            val future = objectMapper.readTree(Contracts.fixture(PAID_FIXTURE))
            (future as ObjectNode).put("schemaVersion", 2)
            sendRaw(future.toString())

            deadLetters.recordsOf(ORDER_KEY, 1) shouldHaveSize 1
            awaitProcessed()
            scores().minus(SENTINEL_PRODUCT) shouldBe emptyMap()
        }
    }

    @Test
    fun `읽을 수 없는 본문은 재시도 없이 DLT로 가고 ALERT 로그에는 예외 메시지 없이 예외 클래스 이름만 남는다`() {
        val deadLetterLogger = LoggerFactory.getLogger(DEAD_LETTER_LOGGER) as Logger
        val appender = ListAppender<ILoggingEvent>().also { listAppender ->
            listAppender.start()
            deadLetterLogger.addAppender(listAppender)
        }
        try {
            topicReader(RankingKafkaConfig.ORDER_EVENTS_DEAD_LETTER_TOPIC).use { deadLetters ->
                sendRaw("{not-json")

                deadLetters.recordsOf(ORDER_KEY, 1) shouldHaveSize 1
            }
            eventually { appender.list shouldHaveSize 1 }
        } finally {
            deadLetterLogger.detachAppender(appender)
        }

        appender.list.single().formattedMessage shouldMatch ALERT_WITHOUT_MESSAGE
    }

    @Test
    fun `소비자를 멈췄다 켜면 밀린 사건이 모두 반영된다`() {
        send("ORDER_PAID")
        awaitProcessed()
        val containers = rankingContainers()
        containers.forEach { container -> container.stop() }
        try {
            send("ORDER_PAID")
            send("ORDER_PAID")

            scores().minus(SENTINEL_PRODUCT) shouldBe mapOf(101L to 2L, 205L to 1L)
        } finally {
            containers.forEach { container -> container.start() }
        }

        eventually(timeoutMillis = 30_000) { scores().minus(SENTINEL_PRODUCT) shouldBe mapOf(101L to 6L, 205L to 3L) }
    }

    private fun send(
        fixture: String,
        eventId: String = UUID.randomUUID().toString(),
        paidAt: String = TestClock.instant().toString(),
        firstItemEdit: (ObjectNode) -> Unit = {},
    ) {
        val node = objectMapper.readTree(Contracts.fixture("order-events/v1/$fixture.json")) as ObjectNode
        node.put("eventId", eventId)
        val data = node.get("data") as ObjectNode
        if (data.has("paidAt") && !data.get("paidAt").isNull) {
            data.put("paidAt", paidAt)
        }
        val items = data.get("items")
        if (items != null && items.isArray) {
            firstItemEdit(items.get(0) as ObjectNode)
        }
        sendRaw(node.toString())
    }

    private fun sendRaw(value: String) {
        KafkaSupport.send(topic = OrderEventListener.ORDER_EVENTS_TOPIC, key = ORDER_KEY, value = value)
    }

    private fun awaitProcessed() {
        val sentinel =
            """{"schemaVersion":1,"type":"ORDER_PAID","eventId":"${UUID.randomUUID()}","orderId":1,"userId":7,""" +
                """"occurredAt":"${TestClock.instant()}","data":{"paidAmount":1,"discountAmount":0,""" +
                """"paidAt":"${TestClock.instant()}","items":[{"productId":$SENTINEL_PRODUCT,"quantity":1}]}}"""
        val before = scores()[SENTINEL_PRODUCT] ?: 0L
        sendRaw(sentinel)
        eventually { scores()[SENTINEL_PRODUCT] shouldBe before + 1 }
    }

    companion object {
        private const val ORDER_KEY = "1"
        private const val PAID_FIXTURE = "order-events/v1/ORDER_PAID.json"
        private const val SENTINEL_PRODUCT = 999_999L
        private const val DEAD_LETTER_LOGGER = "com.commerce.catalog.ranking.DeadLetter"
        private val ALERT_WITHOUT_MESSAGE =
            Regex("ALERT order event moved to DLT topic=order-events partition=\\d+ offset=\\d+ key=1: \\w+")
    }
}
