package commerce.order

import commerce.order.application.*
import commerce.order.domain.*
import commerce.order.infra.coupon.*
import commerce.order.infra.toss.*
import commerce.order.presentation.*
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.sql.DriverManager
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * "동시에 보냈다"가 아니라 "진짜 잠금 뒤에 줄 섰다"를 DB에서 확인합니다.
 * 래치로 동시에 출발시킨 테스트는 우연히 하나씩 처리돼도 통과하므로, 경합을 실제로 만들었는지는 증명하지 못합니다.
 * (heymoa-server의 commitBehind·awaitLockWaiters 방식을 MySQL performance_schema로 옮김)
 */
class LockProofTest : IntegrationTest() {

    /** 지금 이 테이블의 잠금을 기다리는 트랜잭션 수 */
    private fun lockWaiters(table: String) = Env.couponDb.sql(
        "SELECT COUNT(*) FROM performance_schema.data_lock_waits w JOIN performance_schema.data_locks l ON l.ENGINE_LOCK_ID = w.BLOCKING_ENGINE_LOCK_ID WHERE l.OBJECT_NAME = ?",
    ).param(table).query(Int::class.java).single()

    @Test
    fun `선착순 발급은 통계 행 잠금 뒤에 실제로 줄을 선다 - 잠금을 쥔 동안 끝나지 않고, 놓으면 판정`() {
        val t = template(maxIssue = 1)
        DriverManager.getConnection(Env.url("coupon_db"), "root", "root").use { holder ->
            holder.autoCommit = false
            // 다른 사람이 마지막 한 장을 발급하는 중이라고 치고, 통계 행을 잡은 채 커밋하지 않습니다.
            holder.createStatement().executeQuery("SELECT issue_count FROM coupon_template_stats WHERE template_id = $t FOR UPDATE").close()

            val issuing = CompletableFuture.supplyAsync { issue(t, 1) }
            eventually(10_000) { lockWaiters("coupon_template_stats") shouldBeGreaterThan 0 }
            Thread.sleep(300)
            issuing.isDone shouldBe false // 잠금을 쥐고 있는 동안은 판정이 나지 않음

            // 앞사람이 마지막 장을 가져가고 커밋
            holder.createStatement().executeUpdate("UPDATE coupon_template_stats SET issue_count = 1 WHERE template_id = $t")
            holder.commit()

            val res = issuing.get(10, TimeUnit.SECONDS)
            res.body["code"] shouldBe "SOLD_OUT" // 잠금을 얻은 뒤 최신 값(1)으로 판정
        }
    }

    @Test
    fun `같은 쿠폰 예약은 쿠폰 행 잠금 뒤에 줄을 서고, 앞 예약이 커밋되면 409`() {
        val c = issued(template(), 1)
        DriverManager.getConnection(Env.url("coupon_db"), "root", "root").use { holder ->
            holder.autoCommit = false
            // 다른 주문의 예약이 쿠폰 행을 바꾸는 중(커밋 전)
            holder.createStatement().executeUpdate("UPDATE user_coupons SET status = 'RESERVED', holder_attempt_id = 'other' WHERE id = $c")

            val o = orderOf(1, product(20_000) to 1)
            val preparing = CompletableFuture.supplyAsync { preparePayment(o, 1, c) }
            eventually(10_000) { lockWaiters("user_coupons") shouldBeGreaterThan 0 }
            preparing.isDone shouldBe false

            holder.commit()
            preparing.get(10, TimeUnit.SECONDS).code shouldBe "COUPON_HELD"
        }
    }
}
