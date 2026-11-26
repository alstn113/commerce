package commerce.order

import commerce.order.application.*
import commerce.order.domain.*
import commerce.order.infra.coupon.*
import commerce.order.infra.toss.*
import commerce.order.presentation.*
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.StringDeserializer
import org.apache.kafka.common.serialization.StringSerializer
import org.junit.jupiter.api.Test
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import java.time.Duration
import java.util.UUID

/** 알림: 주문 사건 → Kafka → 알림 서비스(inbox 중복 제거) → 발송 작업. */
class NotificationTest : IntegrationTest() {

    private fun rawProducer() = KafkaProducer<String, String>(mapOf(
        "bootstrap.servers" to Env.kafka.bootstrapServers,
        "key.serializer" to StringSerializer::class.java, "value.serializer" to StringSerializer::class.java,
    ))

    @Test
    fun `결제 완료 → 사건 발행 → 알림 서비스가 받아 발송`() {
        val c = issued(template(value = 3_000), 1)
        val o = orderOf(1, product(20_000) to 1)
        pay(o, 1, c)
        relayOrderEvents() shouldBe 1
        eventually { inbox(o) shouldContainExactly listOf("ORDER_PAID") }
        dispatcher()
        notificationStatus(o) shouldContainExactly listOf("ORDER_PAID" to "SENT")
        sender.sent.single().message shouldContain "17000원"
    }

    @Test
    fun `같은 사건이 두 번 와도(적어도 한 번 전달) 알림은 한 번`() {
        val o = orderOf(1, product(20_000) to 1)
        pay(o, 1)
        val payload = db.sql("SELECT payload FROM order_events WHERE order_id = ?").param(o).query(String::class.java).single()
        rawProducer().use { p -> repeat(3) { p.send(ProducerRecord("order-events", o.toString(), payload)).get() } }
        eventually { inbox(o) shouldContainExactly listOf("ORDER_PAID") }
        Thread.sleep(500) // 나머지 두 번이 처리될 시간
        notificationStatus(o).size shouldBe 1
    }

    @Test
    fun `알림 서비스가 꺼져 있던 동안의 사건은 다시 켜면 따라잡는다`() {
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
    fun `주문별 순서 - 결제됨 발행이 실패하면 같은 주문의 취소됨은 기다리고, 다른 주문은 계속 나간다`() {
        val o1 = orderOf(1, product(20_000) to 1)
        val o2 = orderOf(2, product(20_000) to 1)
        pay(o1, 1)
        cancelOrder(o1, 1, null, "CUSTOMER") // o1: PAID, CANCELED 두 사건
        pay(o2, 2)
        eventFaults.failNext.set(1)             // o1의 PAID 발행만 실패

        relayOrderEvents() shouldBe 2        // o1 PAID(실패) + o2 PAID. o1 CANCELED는 앞 사건이 안 나가서 안 집힘
        eventually { inbox(o2) shouldContainExactly listOf("ORDER_PAID") }
        inbox(o1) shouldBe emptyList()

        TestClock.advance(Duration.ofSeconds(2))
        relayOrderEvents() shouldBe 1        // o1 PAID
        relayOrderEvents() shouldBe 1        // 그다음 o1 CANCELED
        eventually { inbox(o1) shouldContainExactly listOf("ORDER_PAID", "ORDER_CANCELED") }
    }

    @Test
    fun `업체 장애 - 소비는 멈추지 않고, 재시도 뒤 복구되면 발송, 한도를 넘으면 DEAD`() {
        val o1 = orderOf(1, product(20_000) to 1)
        val o2 = orderOf(2, product(20_000) to 1)
        pay(o1, 1)
        pay(o2, 2)
        sender.down = true
        relayOrderEvents()
        eventually { (inbox(o1) + inbox(o2)).size shouldBe 2 } // 업체가 죽어도 받기는 계속됨

        repeat(4) { dispatcher(); TestClock.advance(Duration.ofMinutes(2)) }
        notificationStatus(o1).single().second shouldBe "PENDING"  // 4번 실패, 아직 한도 전

        // o1만 살려 보내고, o2는 계속 실패시켜 한도를 넘김
        sender.down = false
        sender.failNext.set(0)
        val ids = Env.notificationDb.sql("SELECT id FROM notifications ORDER BY order_id").query(Long::class.java).list()
        Env.notificationDb.sql("UPDATE notifications SET next_attempt_at = '2100-01-01' WHERE id = ?").param(ids[1]).update()
        dispatcher()
        notificationStatus(o1).single().second shouldBe "SENT"

        sender.down = true
        Env.notificationDb.sql("UPDATE notifications SET next_attempt_at = '2000-01-01' WHERE id = ?").param(ids[1]).update()
        dispatcher()
        notificationStatus(o2).single().second shouldBe "DEAD"
    }

    @Test
    fun `읽을 수 없는 메시지는 DLT로 보내고, 뒤의 정상 사건은 계속 처리`() {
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
    }

    @Test
    fun `알림 DB가 잠깐 안 될 때 정상 사건은 DLT로 버리지 않고 복구 뒤 처리`() {
        val o = orderOf(1, product(20_000) to 1)
        pay(o, 1)
        Env.notificationDb.sql("RENAME TABLE inbox TO inbox_down").update() // DB 일시 장애 흉내
        try {
            relayOrderEvents()
            Thread.sleep(3_000) // 그동안 소비자는 간격을 늘리며 재시도
        } finally {
            Env.notificationDb.sql("RENAME TABLE inbox_down TO inbox").update()
        }
        eventually(40_000) { inbox(o) shouldContainExactly listOf("ORDER_PAID") }
    }

    @Test
    fun `미결제 만료도 알림이 간다`() {
        val o = orderOf(1, product(20_000) to 1)
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrders()
        relayOrderEvents()
        eventually { inbox(o) shouldContainExactly listOf("ORDER_EXPIRED") }
        dispatcher()
        sender.sent.single().message shouldContain "결제 기한"
    }
}
