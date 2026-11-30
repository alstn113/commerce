package com.commerce.catalog.ranking.presentation.consumer

import com.commerce.catalog.config.RankingKafkaConfig
import com.commerce.system.support.AbstractRankingTest
import com.commerce.system.support.Env
import com.commerce.system.support.RankingEnv
import com.commerce.system.support.TestClock
import com.commerce.system.support.TopicReader
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.StringSerializer
import org.junit.jupiter.api.Test
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import tools.jackson.databind.node.ObjectNode
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Duration
import java.util.UUID

class RankingConsumerIT : AbstractRankingTest() {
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
        TopicReader(RankingKafkaConfig.ORDER_EVENTS_DEAD_LETTER_TOPIC).use { deadLetters ->
            send("legacy/ORDER_PAID")
            send("legacy/ORDER_CANCELED")
            send("ORDER_CANCELED-paid-at-unknown")
            send("ORDER_PAID-items-omitted")
            awaitProcessed()

            scores().minus(SENTINEL_PRODUCT).isEmpty() shouldBe true
            deadLetters.valuesWithin(ORDER_KEY, Duration.ofSeconds(1)) shouldHaveSize 0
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
        TopicReader(RankingKafkaConfig.ORDER_EVENTS_DEAD_LETTER_TOPIC).use { deadLetters ->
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
        TopicReader(RankingKafkaConfig.ORDER_EVENTS_DEAD_LETTER_TOPIC).use { deadLetters ->
            send("ORDER_PAID", paidAt = TestClock.instant().plus(Duration.ofMinutes(10)).toString())

            deadLetters.recordsOf(ORDER_KEY, 1) shouldHaveSize 1
        }

        send("ORDER_PAID", paidAt = TestClock.instant().plus(Duration.ofMinutes(4)).toString())

        eventually { bucketScores(currentBucket()) shouldBe mapOf(101L to 2L, 205L to 1L) }
    }

    @Test
    fun `지원하지 않는 schemaVersion의 사건은 DLT로 가고 점수는 변하지 않는다`() {
        TopicReader(RankingKafkaConfig.ORDER_EVENTS_DEAD_LETTER_TOPIC).use { deadLetters ->
            val future = objectMapper.readTree(checkNotNull(javaClass.getResource(PAID_FIXTURE)).readText())
            (future as ObjectNode).put("schemaVersion", 2)
            sendRaw(future.toString())

            deadLetters.recordsOf(ORDER_KEY, 1) shouldHaveSize 1
            awaitProcessed()
            scores().minus(SENTINEL_PRODUCT) shouldBe emptyMap()
        }
    }

    @Test
    fun `읽을 수 없는 본문은 재시도 없이 DLT로 간다`() {
        TopicReader(RankingKafkaConfig.ORDER_EVENTS_DEAD_LETTER_TOPIC).use { deadLetters ->
            sendRaw("{not-json")

            deadLetters.recordsOf(ORDER_KEY, 1) shouldHaveSize 1
        }
    }

    @Test
    fun `소비자를 멈췄다 켜면 밀린 사건이 모두 반영된다`() {
        send("ORDER_PAID")
        awaitProcessed()
        val registry = RankingEnv.app.getBean(KafkaListenerEndpointRegistry::class.java)
        val containers = registry.listenerContainers.filter { container ->
            container.groupId == RankingEnv.consumerGroup
        }
        containers.forEach { container -> container.stop() }
        try {
            send("ORDER_PAID")
            send("ORDER_PAID")

            scores().minus(SENTINEL_PRODUCT) shouldBe mapOf(101L to 2L, 205L to 1L)
        } finally {
            containers.forEach { container -> container.start() }
        }

        eventually { scores().minus(SENTINEL_PRODUCT) shouldBe mapOf(101L to 6L, 205L to 3L) }
    }

    private fun send(
        fixture: String,
        eventId: String = UUID.randomUUID().toString(),
        paidAt: String = TestClock.instant().toString(),
        firstItemEdit: (ObjectNode) -> Unit = {},
    ) {
        val json = checkNotNull(javaClass.getResource("/contracts/order-events/v1/$fixture.json")).readText()
        val node = objectMapper.readTree(json) as ObjectNode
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
        producer().use { producer ->
            producer.send(ProducerRecord(RankingKafkaConfig.ORDER_EVENTS_TOPIC, ORDER_KEY, value)).get()
        }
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

    private fun producer(): KafkaProducer<String, String> {
        return KafkaProducer<String, String>(
            mapOf(
                "bootstrap.servers" to Env.kafka.bootstrapServers,
                "key.serializer" to StringSerializer::class.java,
                "value.serializer" to StringSerializer::class.java,
            ),
        )
    }

    companion object {
        private const val ORDER_KEY = "1"
        private const val PAID_FIXTURE = "/contracts/order-events/v1/ORDER_PAID.json"
        private const val SENTINEL_PRODUCT = 999_999L
    }
}
