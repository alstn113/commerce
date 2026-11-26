package commerce.e2e

import commerce.order.infra.toss.FakeTossPayments.Fault
import commerce.system.support.Http
import commerce.system.support.Res
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * 끝에서 끝까지: 밖에서는 HTTP만 보내고, 그 뒤의 일(쿠폰 확정·사건 발행·Kafka·알림 발송·만료·재조회)은
 * 각 서비스의 스케줄러가 스스로 하게 둔 뒤 결과가 맞춰질 때까지 기다립니다. 인수 테스트와 달리 배치를 테스트가 돌리지 않습니다.
 * 요청은 주문 서버 2대에 번갈아 보냅니다(결제 준비는 1번, 승인은 2번처럼). 테스트끼리는 사용자·상품을 따로 써서 데이터를 지우지 않습니다.
 */
class CommerceEndToEndTest {
    private val env = E2eEnv
    private val coupon = Http { env.coupon }
    private val notification = Http { env.notification }
    private fun order(server: Int, user: Long) = Http(user) { env.orders[server] }

    // ---- 단계 ----

    private fun product(price: Long, stock: Int): Long =
        // 이름에 처음 재고를 적어 두면 /dev/consistency가 "재고 + 살아 있는 주문 수량 = 처음 재고"를 검사합니다.
        (order(0, 0).post("/products", mapOf("name" to "$stock", "price" to price, "stock" to stock)).map["productId"] as Number).toLong()

    private fun couponFor(user: Long, discount: Long = 3_000): Long {
        val t = (coupon.post("/coupon-templates", mapOf("name" to "e2e", "discountType" to "FIXED", "discountValue" to discount,
            "minOrderAmount" to 0, "maxIssueCount" to 100, "validDays" to 30)).map["templateId"] as Number).toLong()
        val r = coupon.post("/coupon-templates/$t/issue", mapOf("userId" to user))
        r.status shouldBe 200
        return (r.map["userCouponId"] as Number).toLong()
    }

    @Suppress("UNCHECKED_CAST")
    private fun couponStatus(user: Long, id: Long) =
        (coupon.get("/users/$user/coupons").body as List<Map<String, Any?>>).single { (it["userCouponId"] as Number).toLong() == id }["status"]

    private fun placeOrder(server: Int, user: Long, productId: Long, qty: Int): Res {
        order(server, user).post("/cart/items/$productId", mapOf("quantity" to qty)).status shouldBe 200
        return order(server, user).post("/orders")
    }

    private data class Ready(val attemptId: String, val amount: Long)

    private fun prepare(server: Int, user: Long, orderId: Long, couponId: Long? = null): Ready {
        val r = order(server, user).post("/orders/$orderId/payments/prepare", mapOf("userCouponId" to couponId))
        r.status shouldBe 200
        return Ready(r.map["attemptId"] as String, (r.map["amount"] as Number).toLong())
    }

    /** 브라우저 결제창 대신 가짜 토스에서 인증하고 successUrl 값으로 승인을 부릅니다. */
    private fun confirm(server: Int, user: Long, orderId: Long, ready: Ready): Res {
        val pk = order(server, user).post("/dev/toss/authenticate", mapOf("orderId" to ready.attemptId, "amount" to ready.amount)).map["paymentKey"]
        return order(server, user).post("/orders/$orderId/payments/confirm", mapOf("paymentKey" to pk, "paymentAttemptId" to ready.attemptId, "amount" to ready.amount))
    }

    private fun orderView(user: Long, orderId: Long) = order(0, user).get("/orders/$orderId").map

    @Suppress("UNCHECKED_CAST")
    private fun notifications(user: Long) = notification.get("/users/$user/notifications").body as List<Map<String, Any?>>

    /** 재고 조회 API가 없어 DB를 직접 봅니다(관찰만, 쓰지 않음). */
    private fun stock(productId: Long) = java.sql.DriverManager.getConnection(env.mysql.jdbcUrl, "root", "root").use { c ->
        c.prepareStatement("SELECT stock FROM products WHERE id = ?").use { s -> s.setLong(1, productId); s.executeQuery().use { it.next(); it.getInt(1) } }
    }

    /** 스케줄러가 일을 끝낼 때까지 기다립니다. 실패하면 마지막 단언 오류를 그대로 보여 줍니다. */
    private fun eventually(timeoutMs: Long = 30_000, check: () -> Unit) {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            try { return check() } catch (e: AssertionError) { if (System.currentTimeMillis() > end) throw e }
            Thread.sleep(200)
        }
    }

    /** 모든 테스트가 끝에 확인: 재고 불일치 0, 승인 없는 PAID 0, 실패 outbox 0. */
    private fun consistent() = eventually {
        val c = order(1, 0).get("/dev/consistency").map
        c["stockMismatch"] shouldBe 0
        c["paidWithoutApproval"] shouldBe 0
        c["outboxFailed"] shouldBe 0
    }

    private fun user() = users.incrementAndGet()

    // ---- 흐름 ----

    @Test
    fun `쿠폰으로 결제하면 쿠폰 확정과 결제 완료 알림이 저절로 끝난다`() {
        val u = user()
        val p = product(20_000, stock = 10)
        val c = couponFor(u)
        val orderId = (placeOrder(0, u, p, 1).map["orderId"] as Number).toLong()

        val ready = prepare(0, u, orderId, c)
        ready.amount shouldBe 17_000L
        couponStatus(u, c) shouldBe "RESERVED"
        confirm(1, u, orderId, ready).status shouldBe 200 // 준비는 1번 서버, 승인은 2번 서버

        eventually {
            orderView(u, orderId)["status"] shouldBe "PAID"
            couponStatus(u, c) shouldBe "USED" // 쿠폰 명령 릴레이
            notifications(u).map { it["type"] to it["status"] } shouldBe listOf("ORDER_PAID" to "SENT") // outbox → Kafka → 알림 발송
        }
        stock(p) shouldBe 9
        consistent()
    }

    @Test
    fun `결제한 주문을 취소하면 환불·재고·쿠폰 복원·취소 알림까지 끝난다`() {
        val u = user()
        val p = product(20_000, stock = 3)
        val c = couponFor(u)
        val orderId = (placeOrder(1, u, p, 1).map["orderId"] as Number).toLong()
        confirm(0, u, orderId, prepare(1, u, orderId, c)).status shouldBe 200
        eventually {
            couponStatus(u, c) shouldBe "USED"
            notifications(u).map { it["status"] } shouldBe listOf("SENT") // 결제 알림이 나간 뒤 취소(안 나갔으면 더 새 취소 알림이 대체함)
        }

        order(0, u).post("/orders/$orderId/cancel", mapOf<String, Any?>()).map["refund"] shouldBe 17_000
        env.pg.canceledAmount(orderView(u, orderId)["activeAttemptId"] as String) shouldBe 17_000L // 토스 쪽 환불

        eventually {
            orderView(u, orderId)["status"] shouldBe "CANCELED"
            couponStatus(u, c) shouldBe "ISSUED"
            notifications(u).map { it["type"] } shouldBe listOf("ORDER_PAID", "ORDER_CANCELED")
            notifications(u).all { it["status"] == "SENT" } shouldBe true
        }
        stock(p) shouldBe 3
        consistent()
    }

    @Test
    fun `인기 상품 재고 5개에 20명이 두 서버로 몰리면 5명만 주문하고 결제까지 끝나 재고가 0이 된다`() {
        val p = product(10_000, stock = 5)
        val buyers = (1..20).map { user() }
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(buyers.size)
        val results = buyers.mapIndexed { i, u ->
            pool.submit<Pair<Long, Res>> { start.await(); u to placeOrder(i % 2, u, p, 1) }
        }
        start.countDown()
        val done = results.map { it.get() }
        pool.shutdown()

        val won = done.filter { it.second.status == 200 }
        won.size shouldBe 5
        done.filter { it.second.status != 200 }.map { it.second.map["code"] }.toSet() shouldBe setOf("OUT_OF_STOCK")

        won.forEachIndexed { i, (u, r) ->
            val orderId = (r.map["orderId"] as Number).toLong()
            confirm((i + 1) % 2, u, orderId, prepare(i % 2, u, orderId)).status shouldBe 200
        }
        eventually { won.forEach { (u, r) -> orderView(u, (r.map["orderId"] as Number).toLong())["status"] shouldBe "PAID" } }
        stock(p) shouldBe 0
        consistent()
    }

    @Test
    fun `승인 응답을 잃어도 재조회 배치가 결제를 끝내고 쿠폰 확정과 알림이 이어진다`() {
        val u = user()
        val p = product(20_000, stock = 10)
        val c = couponFor(u)
        val orderId = (placeOrder(0, u, p, 1).map["orderId"] as Number).toLong()
        val ready = prepare(0, u, orderId, c)

        env.pg.inject(Fault.TIMEOUT_AFTER_APPROVE) // 토스는 승인했는데 응답이 사라짐
        confirm(1, u, orderId, ready).status shouldBe 202
        env.pg.pendingFaults() shouldBe 0 // 주입한 장애를 이 승인이 썼음(다음 테스트로 새지 않음)
        couponStatus(u, c) shouldBe "RESERVED" // 결과를 모르니 쿠폰은 쥔 채로

        // 웹훅 없이도: 재조회 배치(2초 뒤)가 토스를 조회해 승인으로 끝냄
        eventually {
            orderView(u, orderId)["status"] shouldBe "PAID"
            couponStatus(u, c) shouldBe "USED"
            notifications(u).map { it["type"] to it["status"] } shouldBe listOf("ORDER_PAID" to "SENT")
        }
        consistent()
    }

    @Test
    fun `결제창에서 떠나면 만료 배치가 주문을 닫고 재고와 쿠폰을 돌려준다`() {
        val u = user()
        val p = product(20_000, stock = 2)
        val c = couponFor(u)
        val orderId = (placeOrder(1, u, p, 2).map["orderId"] as Number).toLong()
        prepare(1, u, orderId, c)
        stock(p) shouldBe 0
        couponStatus(u, c) shouldBe "RESERVED"

        // 결제 제한 20초가 지나면 만료 배치가 닫고, 쿠폰 해제는 릴레이가 보냄
        eventually(60_000) {
            orderView(u, orderId)["status"] shouldBe "EXPIRED"
            couponStatus(u, c) shouldBe "ISSUED"
        }
        stock(p) shouldBe 2
        eventually { notifications(u).map { it["type"] to it["status"] } shouldBe listOf("ORDER_EXPIRED" to "SENT") }
        consistent()
    }

    companion object {
        /** 테스트마다 새 사용자. 주문 서버가 공유 DB라 겹치지 않게 큰 수부터. */
        private val users = AtomicLong(System.currentTimeMillis() % 1_000_000 * 1_000)
    }
}
