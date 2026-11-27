package commerce.notification.application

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

/** 알림 발송: 업체 장애와 DEAD. */
class DispatchNotificationsServiceIT : AbstractIntegrationTest() {

    @Test
    fun `업체 장애 중에도 받기는 계속하고 한도를 넘긴 알림은 DEAD로 옮긴다`() {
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
}
