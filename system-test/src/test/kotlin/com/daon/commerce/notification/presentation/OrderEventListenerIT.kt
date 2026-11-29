package com.daon.commerce.notification.presentation

import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.Env
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.StringDeserializer
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import java.time.Duration
import java.util.UUID

class OrderEventListenerIT : AbstractIntegrationTest() {

    @Test
    fun `같은 사건이 여러 번 와도 알림은 하나만 만든다`() {
        val orderId = orderOf(1, product(20_000) to 1)
        pay(orderId, 1)
        val payload = orderDatabase.sql("SELECT payload FROM order_events WHERE order_id = ?")
            .param(orderId)
            .query(String::class.java)
            .single()
        rawProducer().use { producer ->
            repeat(3) {
                producer.send(ProducerRecord("order-events", orderId.toString(), payload)).get()
            }
        }
        eventually {
            consumerLag() shouldBe 0
        }
        inbox(orderId) shouldContainExactly listOf("ORDER_PAID")
        notificationStatus(orderId).size shouldBe 1
    }

    @Test
    fun `꺼져 있던 동안의 사건은 다시 켜면 따라잡는다`() {
        val registry = Env.notificationApp.getBean(KafkaListenerEndpointRegistry::class.java)
        registry.stop()
        try {
            val orderId = orderOf(1, product(20_000) to 1)
            pay(orderId, 1)
            relayOrderEventsService()
            consistently(1_000) {
                inbox(orderId) shouldBe emptyList()
            }
            registry.start()
            eventually {
                inbox(orderId) shouldContainExactly listOf("ORDER_PAID")
            }
        } finally {
            registry.start()
        }
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `읽을 수 없는 메시지는 경보를 남기고 DLT로 옮기고 뒤의 사건을 계속 처리한다`(output: CapturedOutput) {
        val orderId = orderOf(1, product(20_000) to 1)
        pay(orderId, 1)
        val consumerGroupId = "poison-${UUID.randomUUID()}"
        val brokenJson = "{깨진 JSON"
        rawProducer().use { producer ->
            producer.send(ProducerRecord("order-events", orderId.toString(), brokenJson)).get()
        }
        relayOrderEventsService()
        eventually {
            inbox(orderId) shouldContainExactly listOf("ORDER_PAID")
        }

        val consumerConfig = mapOf(
            ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to Env.kafka.bootstrapServers,
            ConsumerConfig.GROUP_ID_CONFIG to consumerGroupId,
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
        output.all shouldContain "ALERT event moved to DLT"
    }

    @Test
    fun `알림 DB가 잠깐 안 되면 사건을 버리지 않고 복구 뒤 처리한다`() {
        val orderId = orderOf(1, product(20_000) to 1)
        pay(orderId, 1)
        Env.notificationDatabase.sql("RENAME TABLE inbox TO inbox_down").update()
        try {
            relayOrderEventsService()
            consistently(3_000) {
                consumerLag() shouldBeGreaterThan 0L
            }
        } finally {
            Env.notificationDatabase.sql("RENAME TABLE inbox_down TO inbox").update()
        }
        eventually(40_000) {
            inbox(orderId) shouldContainExactly listOf("ORDER_PAID")
        }
        eventually {
            consumerLag() shouldBe 0
        }
    }
}
