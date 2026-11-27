package commerce.e2e

import commerce.order.payment.infra.tosspayments.FakeTossPayments.Fault
import commerce.system.support.Http
import commerce.system.support.HttpResult
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.sql.DriverManager
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

class CommerceEndToEndTest {
    private val environment = E2eEnv
    private val userClient = Http { environment.userUrl }
    private val couponClient = Http { environment.couponUrl }
    private val notificationClient = Http { environment.notificationUrl }
    private val accessTokens = ConcurrentHashMap<Long, String>()
    private val operatorId by lazy { newAdmin() }

    private data class ReadyPayment(
        val attemptId: String,
        val amount: Long,
    )

    private fun orderClient(
        server: Int,
        userId: Long,
    ): Http {
        return Http(accessToken = accessTokens.getValue(userId)) { environment.orderUrls[server] }
    }

    private fun product(
        price: Long,
        stock: Int,
    ): Long {
        val response = orderClient(server = 0, userId = operatorId).post(
            path = "/products",
            body = mapOf("name" to "$stock", "price" to price, "stock" to stock),
        )
        return (response.map["productId"] as Number).toLong()
    }

    private fun couponFor(
        userId: Long,
        discount: Long = 3_000,
    ): Long {
        val templateResponse = couponClient.withToken(accessTokens.getValue(operatorId)).post(
            path = "/coupon-templates",
            body = mapOf(
                "name" to "e2e",
                "discountType" to "FIXED",
                "discountValue" to discount,
                "minOrderAmount" to 0,
                "maxIssueCount" to 100,
                "validDays" to 30,
            ),
        )
        val templateId = (templateResponse.map["templateId"] as Number).toLong()
        val issueResponse = couponClient
            .withToken(accessTokens.getValue(userId))
            .post("/coupon-templates/$templateId/issue")
        issueResponse.status shouldBe 200
        return (issueResponse.map["userCouponId"] as Number).toLong()
    }

    @Suppress("UNCHECKED_CAST")
    private fun couponStatus(
        userId: Long,
        userCouponId: Long,
    ): Any? {
        val coupons = couponClient
            .withToken(accessTokens.getValue(userId))
            .get("/users/me/coupons")
            .body as List<Map<String, Any?>>
        return coupons.single { coupon -> (coupon["userCouponId"] as Number).toLong() == userCouponId }["status"]
    }

    private fun placeOrder(
        server: Int,
        userId: Long,
        productId: Long,
        quantity: Int,
    ): HttpResult {
        val cartResponse = orderClient(server = server, userId = userId).post(
            path = "/cart/items/$productId",
            body = mapOf("quantity" to quantity),
        )
        cartResponse.status shouldBe 200
        return orderClient(server = server, userId = userId).post("/orders")
    }

    private fun prepare(
        server: Int,
        userId: Long,
        orderId: Long,
        userCouponId: Long? = null,
    ): ReadyPayment {
        val response = orderClient(server = server, userId = userId).post(
            path = "/orders/$orderId/payments/prepare",
            body = mapOf("userCouponId" to userCouponId),
        )
        response.status shouldBe 200
        return ReadyPayment(
            attemptId = response.map["attemptId"] as String,
            amount = (response.map["amount"] as Number).toLong(),
        )
    }

    private fun confirm(
        server: Int,
        userId: Long,
        orderId: Long,
        ready: ReadyPayment,
    ): HttpResult {
        val client = orderClient(server = server, userId = userId)
        val paymentKey = client
            .post(
                path = "/dev/toss/authenticate",
                body = mapOf("orderId" to ready.attemptId, "amount" to ready.amount),
            ).map["paymentKey"]
        return client.post(
            path = "/orders/$orderId/payments/confirm",
            body = mapOf(
                "paymentKey" to paymentKey,
                "paymentAttemptId" to ready.attemptId,
                "amount" to ready.amount,
            ),
        )
    }

    private fun orderView(
        userId: Long,
        orderId: Long,
    ): Map<String, Any?> {
        return orderClient(server = 0, userId = userId).get("/orders/$orderId").map
    }

    @Suppress("UNCHECKED_CAST")
    private fun notifications(userId: Long): List<Map<String, Any?>> {
        return notificationClient
            .withToken(accessTokens.getValue(userId))
            .get("/users/me/notifications")
            .body as List<Map<String, Any?>>
    }

    private fun stock(productId: Long): Int {
        return DriverManager.getConnection(environment.mysql.jdbcUrl, "root", "root").use { connection ->
            connection.prepareStatement("SELECT stock FROM products WHERE id = ?").use { statement ->
                statement.setLong(1, productId)
                statement.executeQuery().use { resultSet ->
                    resultSet.next()
                    resultSet.getInt(1)
                }
            }
        }
    }

    private fun eventually(
        timeoutMs: Long = 30_000,
        check: () -> Unit,
    ) {
        val deadline = System.nanoTime() + Duration.ofMillis(timeoutMs).toNanos()
        while (true) {
            try {
                return check()
            } catch (error: AssertionError) {
                if (System.nanoTime() > deadline) {
                    throw error
                }
            }
            Thread.sleep(POLL_INTERVAL_MILLIS)
        }
    }

    private fun consistent() {
        eventually {
            val consistency = Http { environment.orderUrls[1] }.get("/dev/consistency").map
            consistency["stockMismatch"] shouldBe 0
            consistency["paidWithoutApproval"] shouldBe 0
            consistency["outboxFailed"] shouldBe 0
        }
    }

    private fun newAdmin(): Long {
        val email = "operator-${users.incrementAndGet()}@example.com"
        val userId = register(email)
        DriverManager.getConnection(environment.url("user_db"), "root", "root").use { connection ->
            connection.prepareStatement("UPDATE users SET role = 'ADMIN' WHERE id = ?").use { statement ->
                statement.setLong(1, userId)
                statement.executeUpdate()
            }
        }
        accessTokens[userId] = login(email)
        return userId
    }

    private fun newUser(): Long {
        val email = "buyer-${users.incrementAndGet()}@example.com"
        val userId = register(email)
        accessTokens[userId] = login(email)
        return userId
    }

    private fun register(email: String): Long {
        val registered = userClient.post(
            path = "/users",
            body = mapOf(
                "email" to email,
                "password" to PASSWORD,
                "name" to "구매자",
            ),
        )
        registered.status shouldBe 201
        return (registered.map["userId"] as Number).toLong()
    }

    private fun login(email: String): String {
        val login = userClient.post(
            path = "/auth/tokens",
            body = mapOf(
                "email" to email,
                "password" to PASSWORD,
            ),
        )
        login.status shouldBe 200
        return login.map["accessToken"] as String
    }

    private fun orderIdOf(response: HttpResult): Long {
        return (response.map["orderId"] as Number).toLong()
    }

    @Test
    fun `쿠폰으로 결제하면 쿠폰 확정과 결제 완료 알림이 저절로 끝난다`() {
        val userId = newUser()
        val productId = product(price = 20_000, stock = 10)
        val userCouponId = couponFor(userId)
        val orderId = orderIdOf(placeOrder(server = 0, userId = userId, productId = productId, quantity = 1))

        val ready = prepare(server = 0, userId = userId, orderId = orderId, userCouponId = userCouponId)
        ready.amount shouldBe 17_000L
        couponStatus(userId = userId, userCouponId = userCouponId) shouldBe "RESERVED"
        confirm(server = 1, userId = userId, orderId = orderId, ready = ready).status shouldBe 200

        eventually {
            orderView(userId = userId, orderId = orderId)["status"] shouldBe "PAID"
            couponStatus(userId = userId, userCouponId = userCouponId) shouldBe "USED"
            notifications(userId).map { notification -> notification["type"] to notification["status"] } shouldBe
                listOf("ORDER_PAID" to "SENT")
        }
        stock(productId) shouldBe 9
        consistent()
    }

    @Test
    fun `결제한 주문을 취소하면 환불·재고·쿠폰 복원·취소 알림까지 끝난다`() {
        val userId = newUser()
        val productId = product(price = 20_000, stock = 3)
        val userCouponId = couponFor(userId)
        val orderId = orderIdOf(placeOrder(server = 1, userId = userId, productId = productId, quantity = 1))
        val ready = prepare(server = 1, userId = userId, orderId = orderId, userCouponId = userCouponId)
        confirm(server = 0, userId = userId, orderId = orderId, ready = ready).status shouldBe 200
        eventually { couponStatus(userId = userId, userCouponId = userCouponId) shouldBe "USED" }

        val cancelResponse = orderClient(server = 0, userId = userId).post(
            path = "/orders/$orderId/cancel",
            body = mapOf<String, Any?>(),
        )
        cancelResponse.map["refund"] shouldBe 17_000
        val activeAttemptId = orderView(userId = userId, orderId = orderId)["activeAttemptId"] as String
        environment.fakeTossPayments.canceledAmount(activeAttemptId) shouldBe 17_000L

        eventually {
            orderView(userId = userId, orderId = orderId)["status"] shouldBe "CANCELED"
            couponStatus(userId = userId, userCouponId = userCouponId) shouldBe "ISSUED"
            notifications(userId).map { notification -> notification["type"] } shouldBe
                listOf("ORDER_PAID", "ORDER_CANCELED")
            notifications(userId).all { notification -> notification["status"] == "SENT" } shouldBe true
        }
        stock(productId) shouldBe 3
        consistent()
    }

    @Test
    fun `인기 상품 재고 5개에 20명이 두 서버로 몰리면 5명만 주문하고 결제까지 끝나 재고가 0이 된다`() {
        val productId = product(price = 10_000, stock = 5)
        val buyers = (1..20).map { newUser() }
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(buyers.size)
        val futures = buyers.mapIndexed { index, userId ->
            pool.submit<Pair<Long, HttpResult>> {
                start.await()
                userId to placeOrder(server = index % 2, userId = userId, productId = productId, quantity = 1)
            }
        }
        start.countDown()
        val results = futures.map { future -> future.get() }
        pool.shutdown()

        val winners = results.filter { (_, response) -> response.status == 200 }
        winners.size shouldBe 5
        results
            .filter { (_, response) -> response.status != 200 }
            .map { (_, response) -> response.map["code"] }
            .toSet() shouldBe setOf("OUT_OF_STOCK")

        winners.forEachIndexed { index, (userId, response) ->
            val orderId = orderIdOf(response)
            val ready = prepare(server = index % 2, userId = userId, orderId = orderId)
            confirm(server = (index + 1) % 2, userId = userId, orderId = orderId, ready = ready).status shouldBe 200
        }
        eventually {
            winners.forEach { (userId, response) ->
                orderView(userId = userId, orderId = orderIdOf(response))["status"] shouldBe "PAID"
            }
        }
        stock(productId) shouldBe 0
        consistent()
    }

    @Test
    fun `승인 응답을 잃어도 재조회 배치가 결제를 끝내고 쿠폰 확정과 알림이 이어진다`() {
        val userId = newUser()
        val productId = product(price = 20_000, stock = 10)
        val userCouponId = couponFor(userId)
        val orderId = orderIdOf(placeOrder(server = 0, userId = userId, productId = productId, quantity = 1))
        val ready = prepare(server = 0, userId = userId, orderId = orderId, userCouponId = userCouponId)

        environment.fakeTossPayments.inject(Fault.TIMEOUT_AFTER_APPROVE)
        confirm(server = 1, userId = userId, orderId = orderId, ready = ready).status shouldBe 202
        environment.fakeTossPayments.pendingFaults() shouldBe 0
        couponStatus(userId = userId, userCouponId = userCouponId) shouldBe "RESERVED"

        eventually {
            orderView(userId = userId, orderId = orderId)["status"] shouldBe "PAID"
            couponStatus(userId = userId, userCouponId = userCouponId) shouldBe "USED"
            notifications(userId).map { notification -> notification["type"] to notification["status"] } shouldBe
                listOf("ORDER_PAID" to "SENT")
        }
        consistent()
    }

    @Test
    fun `결제창에서 떠나면 만료 배치가 주문을 닫고 재고와 쿠폰을 돌려준다`() {
        val userId = newUser()
        val productId = product(price = 20_000, stock = 2)
        val userCouponId = couponFor(userId)
        val orderId = orderIdOf(placeOrder(server = 1, userId = userId, productId = productId, quantity = 2))
        prepare(server = 1, userId = userId, orderId = orderId, userCouponId = userCouponId)
        stock(productId) shouldBe 0
        couponStatus(userId = userId, userCouponId = userCouponId) shouldBe "RESERVED"

        eventually(60_000) {
            orderView(userId = userId, orderId = orderId)["status"] shouldBe "EXPIRED"
            couponStatus(userId = userId, userCouponId = userCouponId) shouldBe "ISSUED"
        }
        stock(productId) shouldBe 2
        eventually {
            notifications(userId).map { notification -> notification["type"] to notification["status"] } shouldBe
                listOf("ORDER_EXPIRED" to "SENT")
        }
        consistent()
    }

    companion object {
        private const val POLL_INTERVAL_MILLIS = 200L
        private const val PASSWORD = "password-1234"

        private val users = AtomicLong(System.currentTimeMillis() % 1_000_000 * 1_000)
    }
}
