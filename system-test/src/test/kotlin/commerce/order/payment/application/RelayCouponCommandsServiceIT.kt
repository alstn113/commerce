package commerce.order.payment.application

import commerce.order.cancel.application.dto.CancelOrderCommand
import commerce.order.common.domain.CancelFault
import commerce.order.order.application.dto.OrderQuery
import commerce.order.payment.application.dto.PreparePaymentCommand
import commerce.order.payment.infra.tosspayments.FakeTossPayments.Fault
import commerce.system.support.AbstractIntegrationTest
import commerce.system.support.FaultyCouponHttp.Mode
import commerce.system.support.TestClock
import commerce.system.support.toTimestamp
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
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import java.sql.DriverManager
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class RelayCouponCommandsServiceIT : AbstractIntegrationTest() {
    @Test
    fun `확정보다 복원이 먼저 도착하면 미뤘다가 순서를 회복한다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        faultyCouponHttp.fail("/confirm", Mode.FAIL_BEFORE)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        ).code shouldBe "PAID"
        relayAll()
        cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                quantities = null,
                fault = CancelFault.CUSTOMER,
            ),
        )
        relayAll()
        val restore = outboxRows().last()
        restore.first shouldBe "restore"
        restore.second shouldBe "PENDING"
        orderDatabase
            .sql("SELECT last_result FROM outbox WHERE command = 'restore'")
            .query(String::class.java)
            .single() shouldBe "425 CONFIRM_PENDING"

        TestClock.advance(Duration.ofMinutes(1))
        relayAll()
        outboxRows().map { it.second } shouldBe listOf("DONE", "DONE")
        couponStatus(userCouponId) shouldBe "ISSUED"
        getOrderService(OrderQuery(orderId = orderId)).couponResult shouldBe "RESTORED"
    }

    @Test
    fun `예상 밖 예외가 난 행만 미루고 다음 행은 보낸다`() {
        val firstCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val secondCouponId = issued(
            templateId = template(),
            userId = 2,
        )
        val firstOrderId = orderOf(1, product(20_000) to 1)
        val secondOrderId = orderOf(2, product(20_000) to 1)
        pay(
            orderId = firstOrderId,
            userId = 1,
            userCouponId = firstCouponId,
        )
        pay(
            orderId = secondOrderId,
            userId = 2,
            userCouponId = secondCouponId,
        )
        faultyCouponHttp.fail("/confirm", Mode.CRASH)
        relayAll()
        couponStatus(firstCouponId) shouldBe "RESERVED"
        couponStatus(secondCouponId) shouldBe "USED"
        TestClock.advance(Duration.ofMinutes(1))
        relayAll()
        couponStatus(firstCouponId) shouldBe "USED"
    }

    @Test
    fun `해제가 거절되면 시도를 사람이 볼 상태로 옮긴다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        val paid = pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        relayAll()
        val usageId = "${paid.attemptId}_$userCouponId"
        orderDatabase
            .sql("UPDATE payment_attempts SET status = 'RELEASING' WHERE id = ?")
            .param(paid.attemptId)
            .update()
        orderDatabase
            .sql(
                """
                INSERT INTO outbox(order_id, command, usage_id, payload, status, next_attempt_at, created_at)
                VALUES (?, 'release', ?, '{"reason":"PAYMENT_FAILED","seq":3}', 'PENDING', ?, ?)
                """,
            ).params(orderId, usageId, TestClock.instant().toTimestamp(), TestClock.instant().toTimestamp())
            .update()
        relayAll()
        attempts(orderId).single().status shouldBe "MANUAL_REVIEW"
        couponStatus(userCouponId) shouldBe "USED"
    }

    @Test
    fun `보내다 죽은 작업자의 행은 임대 기한이 지나면 다시 보낸다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        orderDatabase
            .sql(
                """
                UPDATE outbox SET status = 'SENDING', lease_token = 'dead', lease_until = ?
                WHERE command = 'confirm'
                """,
            ).param(TestClock.instant().plusSeconds(30).toTimestamp())
            .update()
        relayAll()
        couponStatus(userCouponId) shouldBe "RESERVED"
        TestClock.advance(Duration.ofSeconds(31))
        relayAll()
        couponStatus(userCouponId) shouldBe "USED"
        outboxRows().single().second shouldBe "DONE"
    }

    @Test
    fun `임대를 빼앗긴 늦은 작업자의 결과는 버린다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        faultyCouponHttp.beforeOnce = "/confirm" to {
            TestClock.advance(Duration.ofSeconds(31))
            relayCouponCommandsService() shouldBe 1
        }
        relayCouponCommandsService()
        val outboxRow = outboxRows().single()
        outboxRow.second shouldBe "DONE"
        outboxRow.third shouldBe 1
        couponStatus(userCouponId) shouldBe "USED"
    }

    @Test
    fun `확정이 같은 순번 다른 본문으로 422를 받아도 이행을 보류한다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        val paid = pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        relayAll()
        orderDatabase
            .sql(
                """
                INSERT INTO outbox(order_id, command, usage_id, payload, status, next_attempt_at, created_at)
                VALUES (?, 'confirm', ?, '{"discountAmount":1,"seq":2}', 'PENDING', ?, ?)
                """,
            ).params(
                orderId,
                "${paid.attemptId}_$userCouponId",
                TestClock.instant().toTimestamp(),
                TestClock.instant().toTimestamp(),
            )
            .update()
        relayAll()
        orderStatus(orderId) shouldBe "HOLD"
    }

    @Test
    fun `읽을 수 없는 행 하나는 실패로 닫고 다른 행은 계속 보낸다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        val earlier = TestClock.instant().minusSeconds(1).toTimestamp()
        orderDatabase
            .sql(
                """
                INSERT INTO outbox(order_id, command, usage_id, payload, status, next_attempt_at, created_at)
                VALUES (?, 'release', 'x_1', '{"reason":"NEW_REASON_FROM_NEWER_VERSION","seq":3}', 'PENDING', ?, ?)
                """,
            ).params(orderId, earlier, earlier)
            .update()
        relayAll()
        couponStatus(userCouponId) shouldBe "USED"
        orderDatabase
            .sql("SELECT status FROM outbox WHERE usage_id = 'x_1'")
            .query(String::class.java)
            .single() shouldBe "FAILED"
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `해제가 계속 실패하면 닫지 않고 다시 보내되 10번째부터 경보를 남긴다`(output: CapturedOutput) {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = userCouponId,
            ),
        ).code shouldBe "READY"
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrdersService()
        repeat(10) {
            circuitBreakerRegistry.circuitBreaker("coupon").reset()
            faultyCouponHttp.fail("/release", Mode.FAIL_BEFORE)
            relayCouponCommandsService()
            TestClock.advance(Duration.ofSeconds(61))
        }
        outboxRows().single().second shouldBe "PENDING"
        output.all shouldContain "retried 10 times"
        output.all.contains("retried 9 times") shouldBe false
        faultyCouponHttp.reset()
        circuitBreakerRegistry.circuitBreaker("coupon").reset()
        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"
    }
}
