package commerce.order

import commerce.order.application.*
import commerce.order.domain.*
import commerce.order.infra.coupon.*
import commerce.order.infra.toss.*
import commerce.order.presentation.*
import commerce.order.FaultyCouponHttp.Mode
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration

/** 6단계: 취소와 복원, 부분 취소 안분, 확정 거절 보상. */
class CancelRestoreTest : IntegrationTest() {

    private fun paidOrder(userCouponId: Long?, vararg lines: Pair<Long, Int>): Pair<Long, String> {
        val o = orderOf(1, *lines)
        val r = pay(o, 1, userCouponId)
        r.code shouldBe "PAID"
        relayAll()
        return o to "${r.attemptId}_$userCouponId"
    }

    @Test
    fun `전체 취소 - 취소 완료 시점에 유효하면 복원`() {
        val c = issued(template(), 1)
        val (o, _) = paidOrder(c, product(20_000) to 1)
        cancelOrder(o, 1, null, "CUSTOMER") shouldBe 17_000L
        relayAll()
        couponStatus(c) shouldBe "ISSUED"
        getOrder(o)["couponResult"] shouldBe "RESTORED"
    }

    @Test
    fun `복원 기준은 도착 시각이 아니라 cancelCompletedAt - 23시59분 취소, 다음 날 도착해도 복원`() {
        val c = issued(template(validDays = 1), 1)
        val (o, _) = paidOrder(c, product(20_000) to 1)
        TestClock.advance(Duration.ofHours(23).plusMinutes(59)) // 만료 1분 전
        cancelOrder(o, 1, null, "CUSTOMER")
        TestClock.advance(Duration.ofMinutes(2))                // 메시지는 만료 뒤 도착
        relayAll()
        getOrder(o)["couponResult"] shouldBe "RESTORED"
        couponStatus(c) shouldBe "EXPIRED" // 원래 만료일 유지: 되돌려졌지만 이미 지남
    }

    @Test
    fun `이미 만료 + 고객 귀책 - 복원 안 함`() {
        val c = issued(template(validDays = 1), 1)
        val (o, _) = paidOrder(c, product(20_000) to 1)
        TestClock.advance(Duration.ofDays(2))
        cancelOrder(o, 1, null, "CUSTOMER")
        relayAll()
        getOrder(o)["couponResult"] shouldBe "NOT_RESTORED"
        couponStatus(c) shouldBe "USED"
    }

    @Test
    fun `이미 만료 + 판매자 귀책 - 보상 쿠폰 한 장, 재전송에도 같은 ID`() {
        val c = issued(template(validDays = 1), 1)
        val (o, usageId) = paidOrder(c, product(20_000) to 1)
        TestClock.advance(Duration.ofDays(2))
        cancelOrder(o, 1, null, "SELLER")
        relayAll()
        getOrder(o)["couponResult"] shouldBe "COMPENSATED"

        val payload = db.sql("SELECT payload FROM outbox WHERE command = 'restore'").query(String::class.java).single()
        @Suppress("UNCHECKED_CAST")
        val again = coupon.post("/internal/usages/$usageId/restore", com.fasterxml.jackson.module.kotlin.jacksonObjectMapper().readValue(payload, Map::class.java) as Map<String, Any?>)
        again.body["replayed"] shouldBe true
        val compensations = Env.couponDb.sql("SELECT id FROM user_coupons WHERE source = 'COMPENSATION'").query(Long::class.java).list()
        compensations.size shouldBe 1
        (again.body["compensationCouponId"] as Number).toLong() shouldBe compensations.single()
    }

    @Test
    fun `확정보다 복원이 먼저 도착 - 425로 미루고 재시도로 순서 회복`() {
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
        getOrder(o)["couponResult"] shouldBe "RESTORED"
    }

    @Test
    fun `부분 취소 - 수량별 안분 금액만 환불, 마지막 수량에서 restore 한 번`() {
        val big = product(101)
        val small = product(1)
        val c = issued(template(type = "RATE", value = 50, min = 0), 1)
        val (o, _) = paidOrder(c, big to 3, small to 1)

        @Suppress("UNCHECKED_CAST")
        val units = getOrder(o)["units"] as List<Map<String, Any?>>
        units.map { it["discount"] } shouldBe listOf(51L, 51L, 50L, 0L) // 합 152 = 304의 50%, 어느 수량도 음수 결제 없음
        units.sumOf { it["paid"] as Long } shouldBe 152L

        val bigItem = units.first()["itemId"] as Long
        val smallItem = units.last()["itemId"] as Long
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
        val attemptId = attempts(o).single()["attemptId"] as String
        pg.canceledAmount(attemptId) shouldBe 152L // 승인액 전부, 넘지 않음
    }

    @Test
    fun `승인 뒤 확정 422 - 이행 보류 → 승인 취소 → 주문 취소 → 쿠폰 해제`() {
        val p = product(20_000, stock = 5)
        val c = issued(template(), 1)
        val o = orderOf(1, p to 1)
        val r = pay(o, 1, c)
        // 주문 서비스 버그 흉내: outbox에 예약 때와 다른 할인액이 실림
        db.sql("UPDATE outbox SET payload = '{\"discountAmount\":2999,\"seq\":2}' WHERE command = 'confirm'").update()
        relayAll()
        orderStatus(o) shouldBe "HOLD"
        usageStatus("${r.attemptId}_$c") shouldBe "CONFIRM_REJECTED"

        cancelHeldOrders()
        orderStatus(o) shouldBe "CANCELED"
        pg.canceledAmount(r.attemptId!!) shouldBe 17_000L
        relayAll()
        usageStatus("${r.attemptId}_$c") shouldBe "RELEASED"
        couponStatus(c) shouldBe "ISSUED"
        db.sql("SELECT stock FROM products WHERE id = ?").param(p).query(Int::class.java).single() shouldBe 5
    }
}
