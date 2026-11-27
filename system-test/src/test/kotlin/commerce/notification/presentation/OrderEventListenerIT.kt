package commerce.notification.presentation

import commerce.order.cancel.application.*
import commerce.order.cancel.domain.*
import commerce.order.cart.application.*
import commerce.order.order.application.*
import commerce.order.order.domain.*
import commerce.order.outbox.application.*
import commerce.order.outbox.domain.*
import commerce.order.outbox.infra.coupon.*
import commerce.order.payment.application.*
import commerce.order.payment.domain.*
import commerce.order.payment.infra.toss.*
import commerce.order.payment.infra.toss.FakeTossPayments.Fault
import commerce.order.product.application.*
import commerce.order.reconciliation.application.*
import commerce.order.reconciliation.domain.*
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import io.kotest.matchers.longs.shouldBeGreaterThan as shouldBeGreaterThanL

/** 알림 서비스의 Kafka 소비자: 중복 제거, 따라잡기, DLT, 일시 장애. */
class OrderEventListenerIT : AbstractIntegrationTest() {

    @Test
    fun `같은 사건이 여러 번 와도 알림은 하나만 만든다`() {
        val o = orderOf(1, product(20_000) to 1)
        pay(o, 1)
        val payload = db.sql("SELECT payload FROM order_events WHERE order_id = ?").param(o).query(String::class.java).single()
        rawProducer().use { p -> repeat(3) { p.send(ProducerRecord("order-events", o.toString(), payload)).get() } }
        eventually { consumerLag() shouldBe 0 } // 세 번 모두 소비·커밋된 뒤에 확인
        inbox(o) shouldContainExactly listOf("ORDER_PAID")
        notificationStatus(o).size shouldBe 1
    }

    @Test
    fun `꺼져 있던 동안의 사건은 다시 켜면 따라잡는다`() {
        val registry = Env.notificationApp.getBean(KafkaListenerEndpointRegistry::class.java)
        registry.stop()
        try {
            val o = orderOf(1, product(20_000) to 1)
            pay(o, 1)
            relayOrderEvents()
            Thread.sleep(1_000)
            inbox(o) shouldBe emptyList()
            registry.start()
            eventually { inbox(o) shouldContainExactly listOf("ORDER_PAID") }
        } finally {
            registry.start()
        }
    }

    @Test
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension::class)
    fun `읽을 수 없는 메시지는 경보를 남기고 DLT로 옮기고 뒤의 사건을 계속 처리한다`(out: org.springframework.boot.test.system.CapturedOutput) {
        val o = orderOf(1, product(20_000) to 1)
        pay(o, 1)
        val poisonKey = "poison-${UUID.randomUUID()}"
        rawProducer().use { it.send(ProducerRecord("order-events", o.toString(), "{깨진 JSON")).get() } // 같은 파티션, 앞에 둠
        relayOrderEvents()
        eventually { inbox(o) shouldContainExactly listOf("ORDER_PAID") }

        KafkaConsumer<String, String>(mapOf(
            ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to Env.kafka.bootstrapServers,
            ConsumerConfig.GROUP_ID_CONFIG to poisonKey, ConsumerConfig.AUTO_OFFSET_RESET_CONFIG to "earliest",
            ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG to StringDeserializer::class.java,
            ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG to StringDeserializer::class.java,
        )).use { c ->
            c.subscribe(listOf("order-events.DLT"))
            val values = mutableListOf<String>()
            val end = System.currentTimeMillis() + 15_000
            while (values.none { it == "{깨진 JSON" } && System.currentTimeMillis() < end) c.poll(Duration.ofMillis(500)).forEach { values += it.value() }
            values.contains("{깨진 JSON") shouldBe true
        }
        out.all shouldContain "ALERT event moved to DLT"
    }

    @Test
    fun `알림 DB가 잠깐 안 되면 사건을 버리지 않고 복구 뒤 처리한다`() {
        val o = orderOf(1, product(20_000) to 1)
        pay(o, 1)
        Env.notificationDb.sql("RENAME TABLE inbox TO inbox_down").update() // DB 일시 장애 흉내
        try {
            relayOrderEvents()
            Thread.sleep(3_000)
            consumerLag() shouldBeGreaterThanL 0L // 소비자가 실패해서 커밋하지 못하고 붙잡고 있음(버리지 않음)
        } finally {
            Env.notificationDb.sql("RENAME TABLE inbox_down TO inbox").update()
        }
        eventually(40_000) { inbox(o) shouldContainExactly listOf("ORDER_PAID") }
        eventually { consumerLag() shouldBe 0 }
    }
}
