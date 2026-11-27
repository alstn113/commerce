package commerce.order.outbox.application

import commerce.order.cancel.application.*
import commerce.order.cancel.application.dto.*
import commerce.order.cancel.application.exception.*
import commerce.order.cancel.application.port.*
import commerce.order.cancel.domain.*
import commerce.order.cart.application.*
import commerce.order.cart.application.dto.*
import commerce.order.cart.application.port.*
import commerce.order.common.application.exception.*
import commerce.order.common.application.port.*
import commerce.order.order.application.*
import commerce.order.order.application.dto.*
import commerce.order.order.application.exception.*
import commerce.order.order.application.port.*
import commerce.order.order.domain.*
import commerce.order.outbox.application.dto.*
import commerce.order.outbox.application.port.*
import commerce.order.outbox.domain.*
import commerce.order.outbox.infra.coupon.*
import commerce.order.outbox.infra.coupon.dto.*
import commerce.order.payment.application.*
import commerce.order.payment.application.dto.*
import commerce.order.payment.application.exception.*
import commerce.order.payment.application.port.*
import commerce.order.payment.domain.*
import commerce.order.payment.infra.toss.*
import commerce.order.payment.infra.toss.FakeTossPayments.Fault
import commerce.order.payment.infra.toss.dto.*
import commerce.order.product.application.*
import commerce.order.product.application.port.*
import commerce.order.reconciliation.application.*
import commerce.order.reconciliation.application.dto.*
import commerce.order.reconciliation.application.port.*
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

/** 쿠폰 명령 릴레이: 순서 회복(425), 부분 실패, 임대. */
class RelayCouponCommandsServiceIT : AbstractIntegrationTest() {

    @Test
    fun `확정보다 복원이 먼저 도착하면 미뤘다가 순서를 회복한다`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        couponFaults.fail("/confirm", Mode.FAIL_BEFORE)
        pay(o, 1, c).code shouldBe "PAID"
        relayAll()                              // confirm 실패 → 재시도 대기
        cancelOrder(o, 1, null, "CUSTOMER")  // 바로 취소
        relayAll()                              // restore가 먼저 도착 → 425
        val restore = outboxRows().last()
        restore.first shouldBe "restore"
        restore.second shouldBe "PENDING"
        db.sql("SELECT last_result FROM outbox WHERE command = 'restore'").query(String::class.java).single() shouldBe "425 CONFIRM_PENDING"

        TestClock.advance(Duration.ofMinutes(1))
        relayAll()                              // confirm(먼저 쌓인 행) → restore 순서로 성공
        outboxRows().map { it.second } shouldBe listOf("DONE", "DONE")
        couponStatus(c) shouldBe "ISSUED"
        getOrder(o).couponResult shouldBe "RESTORED"
    }

    @Test
    fun `예상 밖 예외가 난 행만 미루고 다음 행은 보낸다`() {
        val c1 = issued(template(), 1)
        val c2 = issued(template(), 2)
        val o1 = orderOf(1, product(20_000) to 1)
        val o2 = orderOf(2, product(20_000) to 1)
        pay(o1, 1, c1)
        pay(o2, 2, c2)
        couponFaults.fail("/confirm", Mode.CRASH)
        relayAll()
        couponStatus(c1) shouldBe "RESERVED"
        couponStatus(c2) shouldBe "USED"
        TestClock.advance(Duration.ofMinutes(1))
        relayAll()
        couponStatus(c1) shouldBe "USED"
    }

    @Test
    fun `해제가 거절되면 시도를 사람이 볼 상태로 옮긴다`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        val r = pay(o, 1, c)
        relayAll() // CONFIRMED
        val usageId = "${r.attemptId}_$c"
        // 주문 서비스 버그 흉내: 확정된 사용 건에 해제를 보냄 → 쿠폰 서비스 409
        db.sql("UPDATE payment_attempts SET status = 'RELEASING' WHERE id = ?").param(r.attemptId).update()
        db.sql(
            """INSERT INTO outbox(order_id, command, usage_id, payload, status, next_attempt_at, created_at)
               VALUES (?, 'release', ?, '{"reason":"PAYMENT_FAILED","seq":3}', 'PENDING', ?, ?)""",
        ).params(o, usageId, TestClock.instant().ts(), TestClock.instant().ts()).update()
        relayAll()
        attempts(o).single().status shouldBe "MANUAL_REVIEW"
        couponStatus(c) shouldBe "USED"
    }

    @Test
    fun `보내다 죽은 작업자의 행은 임대 기한이 지나면 다시 보낸다`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        pay(o, 1, c)
        // 작업자가 행을 집고(SENDING) 결과를 쓰기 전에 죽은 상태
        db.sql("UPDATE outbox SET status = 'SENDING', lease_token = 'dead', lease_until = ? WHERE command = 'confirm'")
            .param(TestClock.instant().plusSeconds(30).ts()).update()
        relayAll()
        couponStatus(c) shouldBe "RESERVED" // 기한 전에는 아무도 안 집음
        TestClock.advance(Duration.ofSeconds(31))
        relayAll()
        couponStatus(c) shouldBe "USED"
        outboxRows().single().second shouldBe "DONE"
    }

    @Test
    fun `임대를 빼앗긴 늦은 작업자의 결과는 버린다`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        pay(o, 1, c)
        // 작업자 A가 보내기 직전에 멈춤 → 임대 만료 → 작업자 B가 집어서 끝냄 → A가 깨어나 보내고 기록하려 함
        couponFaults.beforeOnce = "/confirm" to {
            TestClock.advance(Duration.ofSeconds(31))
            relayCouponCommands() shouldBe 1 // B
        }
        relayCouponCommands() // A
        val row = outboxRows().single()
        row.second shouldBe "DONE"
        row.third shouldBe 1 // B의 기록만 반영됨
        couponStatus(c) shouldBe "USED"
    }

    @Test
    fun `확정이 같은 순번 다른 본문으로 422를 받아도 이행을 보류한다`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        val r = pay(o, 1, c)
        relayAll() // 3,000원으로 확정 기록
        // 주문 서비스 버그 흉내: 같은 사용 건에 다른 할인액으로 확정을 한 번 더 보냄 → IDEMPOTENCY_MISMATCH 422
        db.sql("""INSERT INTO outbox(order_id, command, usage_id, payload, status, next_attempt_at, created_at)
                  VALUES (?, 'confirm', ?, '{"discountAmount":1,"seq":2}', 'PENDING', ?, ?)""")
            .params(o, "${r.attemptId}_$c", TestClock.instant().ts(), TestClock.instant().ts()).update()
        relayAll()
        orderStatus(o) shouldBe "HOLD"
    }

    @Test
    fun `읽을 수 없는 행 하나는 실패로 닫고 다른 행은 계속 보낸다`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        pay(o, 1, c)
        db.sql("""INSERT INTO outbox(order_id, command, usage_id, payload, status, next_attempt_at, created_at)
                  VALUES (?, 'release', 'x_1', '{"reason":"NEW_REASON_FROM_NEWER_VERSION","seq":3}', 'PENDING', ?, ?)""")
            .params(o, TestClock.instant().minusSeconds(1).ts(), TestClock.instant().minusSeconds(1).ts()).update() // 앞에 둠
        relayAll()
        couponStatus(c) shouldBe "USED"
        db.sql("SELECT status FROM outbox WHERE usage_id = 'x_1'").query(String::class.java).single() shouldBe "FAILED"
    }

    @Test
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension::class)
    fun `해제가 계속 실패하면 닫지 않고 다시 보내되 10번째부터 경보를 남긴다`(out: org.springframework.boot.test.system.CapturedOutput) {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        preparePayment(o, 1, c).code shouldBe "READY"
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrders()
        repeat(10) {
            couponFaults.fail("/release", Mode.FAIL_BEFORE)
            relayCouponCommands()
            TestClock.advance(Duration.ofSeconds(61))
        }
        outboxRows().single().second shouldBe "PENDING"
        out.all shouldContain "retried 10 times"
        out.all.contains("retried 9 times") shouldBe false
        relayAll()
        couponStatus(c) shouldBe "ISSUED"
    }
}
