package com.commerce.notification.presentation

import com.commerce.notification.NotificationIntegrationTest
import com.commerce.support.Containers
import com.commerce.support.TestClock
import com.commerce.support.consistently
import com.commerce.support.eventually
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.common.serialization.StringDeserializer
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import java.time.Duration
import java.util.UUID

class OrderEventListenerIT : NotificationIntegrationTest() {
    @Test
    fun `같은 사건이 여러 번 와도 알림은 하나만 만든다`() {
        val orderId = 1L
        val payload = paidEvent(orderId)
        repeat(3) {
            publish(orderId = orderId, payload = payload)
        }
        eventually {
            consumerLag() shouldBe 0
        }
        inbox(orderId) shouldContainExactly listOf("ORDER_PAID")
        notificationStatus(orderId).size shouldBe 1
    }

    @Test
    fun `수신 기록이 없어도 기존 발송 결과를 보존하고 같은 파티션의 다음 사건을 처리한다`() {
        val orderId = 1L
        val eventId = UUID.randomUUID().toString()
        val payload = paidEvent(orderId, eventId = eventId)
        publish(orderId, payload)
        eventually { notificationStatus(orderId).size shouldBe 1 }
        notificationDatabase
            .sql(
                "UPDATE notifications SET status = 'UNKNOWN' WHERE event_id = ?",
            ).param(eventId)
            .update()
        notificationDatabase.sql("DELETE FROM inbox WHERE event_id = ?").param(eventId).update()

        publish(orderId, payload)
        publish(orderId, paidEvent(orderId))

        eventually {
            inbox(orderId) shouldContainExactly listOf("ORDER_PAID", "ORDER_PAID")
            notificationStatus(orderId).map { (_, status) -> status } shouldContainExactly listOf("UNKNOWN", "PENDING")
            consumerLag() shouldBe 0
        }
    }

    @Test
    fun `발생한 지 90일이 지난 사건을 재생해도 알림을 다시 만들지 않는다`() {
        val orderId = 1L
        val old = paidEvent(orderId)
        TestClock.advance(Duration.ofDays(91))

        publish(orderId, old)
        publish(orderId, paidEvent(orderId))

        eventually {
            inbox(orderId) shouldContainExactly listOf("ORDER_PAID")
            notificationStatus(orderId).map { (_, status) -> status } shouldContainExactly listOf("PENDING")
            consumerLag() shouldBe 0
        }
    }

    @Test
    fun `꺼져 있던 동안의 사건은 다시 켜면 따라잡는다`() {
        val orderId = 1L
        kafkaListenerEndpointRegistry.stop()
        try {
            publish(orderId = orderId, payload = paidEvent(orderId))
            consistently(STOPPED_WINDOW_MILLIS) {
                inbox(orderId) shouldBe emptyList()
            }
            kafkaListenerEndpointRegistry.start()
            eventually {
                inbox(orderId) shouldContainExactly listOf("ORDER_PAID")
            }
        } finally {
            kafkaListenerEndpointRegistry.start()
        }
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `읽을 수 없는 메시지는 경보를 남기고 DLT로 옮기고 뒤의 사건을 계속 처리한다`(output: CapturedOutput) {
        val orderId = 1L
        val brokenJson = "{깨진 JSON"
        publish(orderId = orderId, payload = brokenJson)
        publish(orderId = orderId, payload = paidEvent(orderId))
        eventually {
            inbox(orderId) shouldContainExactly listOf("ORDER_PAID")
        }

        val consumerConfig = mapOf(
            ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to Containers.kafka.bootstrapServers,
            ConsumerConfig.GROUP_ID_CONFIG to "poison-${UUID.randomUUID()}",
            ConsumerConfig.AUTO_OFFSET_RESET_CONFIG to "earliest",
            ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG to StringDeserializer::class.java,
            ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG to StringDeserializer::class.java,
        )
        KafkaConsumer<String, String>(consumerConfig).use { consumer ->
            consumer.subscribe(listOf("order-events.DLT"))
            val values = mutableListOf<String>()
            val deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos()
            while (values.none { value -> value == brokenJson } && System.nanoTime() < deadline) {
                consumer.poll(Duration.ofMillis(500)).forEach { record ->
                    values += record.value()
                }
            }
            values.contains(brokenJson) shouldBe true
        }
        val alert = output.all.lines().single { line -> "ALERT event moved to DLT" in line }
        alert shouldContain "key=$orderId"
        alert shouldNotContain "깨진"
    }

    @Test
    fun `알림 DB가 잠깐 안 되면 사건을 버리지 않고 복구 뒤 처리한다`() {
        val orderId = 1L
        notificationDatabase.sql("RENAME TABLE inbox TO inbox_down").update()
        try {
            publish(orderId = orderId, payload = paidEvent(orderId))
            consistently(RETRY_WINDOW_MILLIS) {
                consumerLag() shouldBeGreaterThan 0L
            }
        } finally {
            notificationDatabase.sql("RENAME TABLE inbox_down TO inbox").update()
        }
        eventually(40_000) {
            inbox(orderId) shouldContainExactly listOf("ORDER_PAID")
        }
        eventually {
            consumerLag() shouldBe 0
        }
    }

    companion object {
        private const val STOPPED_WINDOW_MILLIS = 300L
        private const val RETRY_WINDOW_MILLIS = 500L
    }
}
