package commerce.order.cancel.application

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
import commerce.order.outbox.application.*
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

/** 취소와 복원(cancelCompletedAt 기준), 부분 취소 안분. */
class CancelOrderServiceIT : AbstractIntegrationTest() {

    @Test
    fun `전체 취소가 끝난 시점에 쿠폰이 유효하면 복원한다`() {
        val c = issued(template(), 1)
        val (o, _) = paidOrder(c, product(20_000) to 1)
        cancelOrder(o, 1, null, "CUSTOMER") shouldBe 17_000L
        relayAll()
        couponStatus(c) shouldBe "ISSUED"
        getOrder(o).couponResult shouldBe "RESTORED"
    }

    @Test
    fun `복원은 도착 시각이 아니라 취소 완료 시각으로 판정한다`() {
        val c = issued(template(validDays = 1), 1)
        val (o, _) = paidOrder(c, product(20_000) to 1)
        TestClock.advance(Duration.ofHours(23).plusMinutes(59)) // 만료 1분 전
        cancelOrder(o, 1, null, "CUSTOMER")
        TestClock.advance(Duration.ofMinutes(2))                // 메시지는 만료 뒤 도착
        relayAll()
        getOrder(o).couponResult shouldBe "RESTORED"
        couponStatus(c) shouldBe "EXPIRED" // 원래 만료일 유지: 되돌려졌지만 이미 지남
    }

    @Test
    fun `이미 만료된 쿠폰은 고객 귀책이면 복원하지 않는다`() {
        val c = issued(template(validDays = 1), 1)
        val (o, _) = paidOrder(c, product(20_000) to 1)
        TestClock.advance(Duration.ofDays(2))
        cancelOrder(o, 1, null, "CUSTOMER")
        relayAll()
        getOrder(o).couponResult shouldBe "NOT_RESTORED"
        couponStatus(c) shouldBe "USED"
    }

    @Test
    fun `이미 만료된 쿠폰은 판매자 귀책이면 보상 쿠폰을 한 장만 준다`() {
        val c = issued(template(validDays = 1), 1)
        val (o, usageId) = paidOrder(c, product(20_000) to 1)
        TestClock.advance(Duration.ofDays(2))
        cancelOrder(o, 1, null, "SELLER")
        relayAll()
        getOrder(o).couponResult shouldBe "COMPENSATED"

        val payload = db.sql("SELECT payload FROM outbox WHERE command = 'restore'").query(String::class.java).single()
        @Suppress("UNCHECKED_CAST")
        val again = coupon.post("/internal/usages/$usageId/restore", tools.jackson.module.kotlin.jacksonObjectMapper().readValue(payload, Map::class.java) as Map<String, Any?>)
        again.body["replayed"] shouldBe true
        val compensations = Env.couponDb.sql("SELECT id FROM user_coupons WHERE source = 'COMPENSATION'").query(Long::class.java).list()
        compensations.size shouldBe 1
        (again.body["compensationCouponId"] as Number).toLong() shouldBe compensations.single()
    }

    @Test
    fun `부분 취소는 수량별 안분 금액만 환불하고 마지막 수량에서 복원을 한 번 보낸다`() {
        val big = product(101)
        val small = product(1)
        val c = issued(template(type = "RATE", value = 50, min = 0), 1)
        val (o, _) = paidOrder(c, big to 3, small to 1)

        @Suppress("UNCHECKED_CAST")
        val units = getOrder(o).units
        units.map { it.discount } shouldBe listOf(51L, 51L, 50L, 0L) // 합 152 = 304의 50%, 어느 수량도 음수 결제 없음
        units.sumOf { it.paid } shouldBe 152L

        val bigItem = units.first().itemId
        val smallItem = units.last().itemId
        cancelOrder(o, 1, mapOf(bigItem to 1), "CUSTOMER") shouldBe 51L // 뒤 수량(할인 50) → 실결제 51
        relayAll()
        orderStatus(o) shouldBe "PAID"
        couponStatus(c) shouldBe "USED" // 부분 취소는 쿠폰 복원 안 함
        outboxRows().count { it.first == "restore" } shouldBe 0

        cancelOrder(o, 1, mapOf(bigItem to 2, smallItem to 1), "CUSTOMER") shouldBe 101L
        relayAll()
        orderStatus(o) shouldBe "CANCELED"
        outboxRows().count { it.first == "restore" } shouldBe 1
        couponStatus(c) shouldBe "ISSUED"
        val attemptId = attempts(o).single().attemptId
        pg.canceledAmount(attemptId) shouldBe 152L // 승인액 전부, 넘지 않음
    }

    @Test
    fun `부분 취소는 남은 금액만 PG에서 취소하고 마지막에 전액 취소 상태가 된다`() {
        val o = orderOf(1, product(1_000) to 2)
        val r = pay(o, 1)
        @Suppress("UNCHECKED_CAST")
        val item = getOrder(o).units.first().itemId
        cancelOrder(o, 1, mapOf(item to 1), "CUSTOMER")
        pg.getByOrderId(r.attemptId!!)!!.status shouldBe "PARTIAL_CANCELED"
        cancelOrder(o, 1, null, "CUSTOMER")
        pg.getByOrderId(r.attemptId!!)!!.let { it.status shouldBe "CANCELED"; it.balanceAmount shouldBe 0L }
    }

    @Test
    fun `커밋 실패 뒤 다른 묶음으로 다시 취소해도 같은 수량은 한 번만 환불한다`() {
        val o = orderOf(1, product(1_000) to 3)
        val attemptId = pay(o, 1).attemptId!!
        val first = units(o).last()
        // 1번 수량 환불은 PG에서 됐는데 우리 커밋이 실패한 상황
        pg.cancel(paymentKey(attemptId), "고객 요청", first.paid, "cancel:${first.unitId}")

        cancelOrder(o, 1, null, "CUSTOMER") shouldBe 3_000L
        pg.canceledAmount(attemptId) shouldBe 3_000L // 4,000이 아님
    }

    @org.springframework.beans.factory.annotation.Autowired lateinit var pgCancel: PgCancelHandler

    @Test
    fun `같은 키로 다시 보내면 처음 저장한 금액과 사유를 그대로 쓴다`() {
        val o = orderOf(1, product(10_000) to 2)
        val r = pay(o, 1)
        val key = paymentKey(r.attemptId!!)
        pgCancel.send(pgCancel.record("cancel:test", r.attemptId!!, key, 10_000, "고객 요청"))
        pgCancel.send(pgCancel.record("cancel:test", r.attemptId!!, key, 20_000, "다른 사유")) // 버그로 금액이 바뀐 재전송
        pg.canceledAmount(r.attemptId!!) shouldBe 10_000L
        db.sql("SELECT amount FROM pg_cancel_requests WHERE idempotency_key = 'cancel:test'").query(Long::class.java).single() shouldBe 10_000L
    }

    @Test
    fun `첫 전송 뒤 14일이 지난 취소는 다시 보내지 않고 사람 확인으로 넘긴다`() {
        val o = orderOf(1, product(10_000) to 1)
        val r = pay(o, 1)
        val unitId = units(o).single().unitId
        // 15일 전에 보냈는데 우리 커밋이 실패했던 취소(토스 멱등키는 이미 만료)
        db.sql("""INSERT INTO pg_cancel_requests(idempotency_key, attempt_id, payment_key, amount, reason, first_sent_at)
                  VALUES (?, ?, ?, 10000, '고객 요청', ?)""")
            .params("cancel:$unitId", r.attemptId!!, paymentKey(r.attemptId!!), TestClock.instant().minus(Duration.ofDays(15)).ts()).update()
        shouldThrow<CancelNeedsReviewException> { cancelOrder(o, 1, null, "CUSTOMER") }
        pg.canceledAmount(r.attemptId!!) shouldBe 0L
        orderStatus(o) shouldBe "PAID"
    }

    @Test
    fun `취소 요청은 토스를 부르기 전에 남아 부르는 쪽이 실패해도 기록이 있다`() {
        val o = orderOf(1, product(10_000) to 1)
        pay(o, 1)
        cancelOrder(o, 1, null, "CUSTOMER")
        db.sql("SELECT COUNT(*) FROM pg_cancel_requests WHERE completed_at IS NOT NULL").query(Int::class.java).single() shouldBe 1
    }

    @Test
    fun `커넥션 풀보다 많은 취소가 동시에 와도 모두 끝난다`() {
        val orders = (1..12).map { orderOf(1, product(1_000) to 1).also { pay(it, 1) } }
        val start = java.util.concurrent.CountDownLatch(1)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(orders.size)
        val jobs = orders.map { o -> pool.submit<Any> { start.await(); runCatching { cancelOrder(o, 1, null, "CUSTOMER") }.getOrElse { it.toString() } } }
        start.countDown()
        jobs.map { it.get(60, java.util.concurrent.TimeUnit.SECONDS) } shouldBe List(orders.size) { 1_000L }
        pool.shutdown()
    }
}
