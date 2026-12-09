package com.commerce.e2e

import com.commerce.support.Http
import com.commerce.support.HttpResult
import com.commerce.support.eventually
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import java.sql.DriverManager
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

class CommerceEndToEndTest {
    private val environment = E2eEnv
    private val gateway = Http { environment.gatewayUrl }
    private val accessTokens = ConcurrentHashMap<Long, String>()
    private val skuIds = ConcurrentHashMap<Long, Long>()
    private val operatorId by lazy { newAdmin() }

    private data class ReadyPayment(val attemptId: String, val amount: Long)

    private fun clientOf(userId: Long): Http {
        return gateway.withToken(accessTokens.getValue(userId))
    }

    private fun product(price: Long, stock: Int): Long {
        val response = clientOf(operatorId).post(
            path = "/api/v1/products",
            body = mapOf("name" to "$stock", "price" to price, "stock" to stock),
        )
        val productId = (response.map["productId"] as Number).toLong()
        skuIds[productId] = (response.map["skuIds"] as List<*>).single().let { skuId -> (skuId as Number).toLong() }
        return productId
    }

    private fun couponFor(userId: Long, discount: Long = 3_000): Long {
        val templateResponse = clientOf(operatorId).post(
            path = "/api/v1/coupon-templates",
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
        val issueResponse = clientOf(userId).post("/api/v1/coupon-templates/$templateId/issue")
        issueResponse.status shouldBe 200
        return (issueResponse.map["userCouponId"] as Number).toLong()
    }

    @Suppress("UNCHECKED_CAST")
    private fun couponStatus(userId: Long, userCouponId: Long): Any? {
        val response = clientOf(userId).get("/api/v1/users/me/coupons")
        response.status shouldBe 200
        val coupons = response.body as List<Map<String, Any?>>
        return coupons.single { coupon -> (coupon["userCouponId"] as Number).toLong() == userCouponId }["status"]
    }

    private fun placeOrder(
        userId: Long,
        productId: Long,
        quantity: Int,
        server: Http = clientOf(userId),
        userCouponId: Long? = null,
    ): HttpResult {
        val cartResponse = server.post(
            path = "/api/v1/cart/items/${skuIds.getValue(productId)}",
            body = mapOf("quantity" to quantity),
        )
        cartResponse.status shouldBe 200
        return placeCart(server = server, skuIdsToBuy = listOf(skuIds.getValue(productId)), userCouponId = userCouponId)
    }

    private fun placeCart(server: Http, skuIdsToBuy: List<Long>, userCouponId: Long? = null): HttpResult {
        val checkout = server.post("/api/v1/checkouts", mapOf("skuIds" to skuIdsToBuy))
        checkout.status shouldBe 201
        val checkoutId = (checkout.map["checkoutId"] as Number).toLong()
        var payAmount = (checkout.map["payAmount"] as Number).toLong()
        if (userCouponId != null) {
            val selected = server.put("/api/v1/checkouts/$checkoutId/coupon", mapOf("userCouponId" to userCouponId))
            selected.status shouldBe 200
            payAmount = (selected.map["payAmount"] as Number).toLong()
        }
        return server.post("/api/v1/checkouts/$checkoutId/orders", mapOf("expectedAmount" to payAmount))
    }

    private fun directTo(serverIndex: Int, userId: Long): Http {
        return Http { environment.orderUrls[serverIndex] }.withToken(accessTokens.getValue(userId))
    }

    private fun readyOf(placed: HttpResult): ReadyPayment {
        placed.status shouldBe 200
        return ReadyPayment(
            attemptId = placed.map["attemptId"] as String,
            amount = (placed.map["amount"] as Number).toLong(),
        )
    }

    private fun confirm(userId: Long, orderId: Long, ready: ReadyPayment): HttpResult {
        val paymentKey = environment.fakePg.authenticate(attemptId = ready.attemptId, amount = ready.amount)
        return clientOf(userId).post(
            path = "/api/v1/orders/$orderId/payments/confirm",
            body = mapOf(
                "paymentKey" to paymentKey,
                "paymentAttemptId" to ready.attemptId,
                "amount" to ready.amount,
            ),
        )
    }

    private fun orderView(userId: Long, orderId: Long): Map<String, Any?> {
        return clientOf(userId).get("/api/v1/orders/$orderId").map
    }

    @Suppress("UNCHECKED_CAST")
    private fun notifications(userId: Long): List<Map<String, Any?>> {
        val response = clientOf(userId).get("/api/v1/users/me/notifications")
        response.status shouldBe 200
        return response.body as List<Map<String, Any?>>
    }

    private fun stock(productId: Long): Int {
        return DriverManager.getConnection(environment.url("order_db"), "root", "root").use { connection ->
            connection
                .prepareStatement(
                    "SELECT COALESCE(SUM(available_quantity), 0) FROM skus WHERE product_id = ?",
                ).use { statement ->
                    statement.setLong(1, productId)
                    statement.executeQuery().use { resultSet ->
                        resultSet.next()
                        resultSet.getInt(1)
                    }
                }
        }
    }

    private fun movePaymentDeadlineToPast(orderId: Long) {
        DriverManager.getConnection(environment.url("order_db"), "root", "root").use { connection ->
            connection
                .prepareStatement(
                    """
                    UPDATE orders
                    SET payment_start_deadline = UTC_TIMESTAMP(6) - INTERVAL 1 SECOND
                    WHERE id = ? AND status = 'PENDING'
                    """.trimIndent(),
                ).use { statement ->
                    statement.setLong(1, orderId)
                    statement.executeUpdate() shouldBe 1
                }
        }
    }

    private fun consistent() {
        eventually {
            val consistency = Http { environment.orderUrls.first() }.get("/dev/consistency").map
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
        val registered = gateway.post(
            path = "/api/v1/users",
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
        val login = gateway.post(
            path = "/api/v1/auth/tokens",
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
        val placed = placeOrder(userId = userId, productId = productId, quantity = 1, userCouponId = userCouponId)
        val orderId = orderIdOf(placed)

        val ready = readyOf(placed)
        ready.amount shouldBe 17_000L
        couponStatus(userId = userId, userCouponId = userCouponId) shouldBe "RESERVED"
        confirm(userId = userId, orderId = orderId, ready = ready).status shouldBe 200

        eventually {
            orderView(userId = userId, orderId = orderId)["status"] shouldBe "PAID"
            couponStatus(userId = userId, userCouponId = userCouponId) shouldBe "USED"
            val sentNotifications = notifications(userId)
            sentNotifications.size shouldBe 1
            val notification = sentNotifications.single()
            notification["type"] shouldBe "ORDER_PAID"
            notification["status"] shouldBe "SENT"
            (notification["message"] as String) shouldContain "17000원"
        }
        stock(productId) shouldBe 9
        consistent()
    }

    @Test
    fun `앞문으로 상품은 누구나 조회하고 관리자만 바꾸거나 지우며 삭제된 상품은 조회되지 않는다`() {
        val userId = newUser()
        val productId = product(price = 20_000, stock = 3)
        val path = "/api/v1/products/$productId"

        gateway.get(path).map["price"] shouldBe 20_000
        gateway.get("/api/v1/products?size=5").status shouldBe 200
        val skuPath = "$path/skus/${skuIds.getValue(productId)}"
        clientOf(userId).patch(skuPath, mapOf("price" to 1_000)).status shouldBe 403
        clientOf(userId).patch(path, mapOf("name" to "남의 상품")).status shouldBe 403
        clientOf(userId).post("$path/skus", mapOf("price" to 1_000, "stock" to 1)).status shouldBe 403
        clientOf(userId).delete(skuPath).status shouldBe 403
        clientOf(operatorId).patch(skuPath, mapOf("price" to 25_000)).status shouldBe 200
        val addedSku = clientOf(operatorId).post("$path/skus", mapOf("price" to 30_000, "stock" to 1))
        addedSku.status shouldBe 409
        clientOf(operatorId).delete("$path/skus/${(skuIds.getValue(productId))}").status shouldBe 409
        gateway.get(path).map["price"] shouldBe 25_000
        clientOf(operatorId).delete(path).status shouldBe 204
        gateway.get(path).status shouldBe 404
        gateway.get("/internal/v1/products?ids=$productId").status shouldBe 404
    }

    @Suppress("UNCHECKED_CAST")
    private fun listedOrderIds(response: HttpResult): List<Long> {
        val items = response.map["items"] as List<Map<String, Any?>>
        return items.map { item -> (item["orderId"] as Number).toLong() }
    }

    @Test
    fun `앞문으로 내 주문 목록을 읽으면 다른 사용자의 before와 userId와 위조 헤더를 보내도 토큰 소유자의 주문만 보인다`() {
        val buyerId = newUser()
        val strangerId = newUser()
        val productId = product(price = 12_000, stock = 10)
        val buyerOrderId = orderIdOf(placeOrder(userId = buyerId, productId = productId, quantity = 2))
        val strangerOrderId = orderIdOf(placeOrder(userId = strangerId, productId = productId, quantity = 1))

        val own = clientOf(buyerId).get("/api/v1/orders")
        own.status shouldBe 200
        listedOrderIds(own) shouldBe listOf(buyerOrderId)
        val item = (own.map["items"] as List<*>).single() as Map<*, *>
        item["status"] shouldBe "PENDING"
        item["totalAmount"] shouldBe 24_000
        item["itemCount"] shouldBe 1
        item["representativeName"] shouldBe "10"
        own.map["nextBefore"] shouldBe null

        val probing = clientOf(buyerId)
            .withHeader("X-User-Id", strangerId.toString())
            .get("/api/v1/orders?before=${strangerOrderId + 1}&userId=$strangerId&size=50")
        probing.status shouldBe 200
        listedOrderIds(probing) shouldBe listOf(buyerOrderId)
        listedOrderIds(clientOf(strangerId).get("/api/v1/orders")) shouldBe listOf(strangerOrderId)
        gateway.get("/api/v1/orders").status shouldBe 401
        gateway.get("/api/v1/orders?size=0").status shouldBe 401
        clientOf(buyerId).get("/api/v1/orders?size=0").map["code"] shouldBe "INVALID_ORDER_LIST_QUERY"
    }

    @Test
    fun `결제한 주문을 취소하면 환불·재고·쿠폰 복원·취소 알림까지 끝난다`() {
        val userId = newUser()
        val productId = product(price = 20_000, stock = 3)
        val userCouponId = couponFor(userId)
        val placed = placeOrder(userId = userId, productId = productId, quantity = 1, userCouponId = userCouponId)
        val orderId = orderIdOf(placed)
        confirm(userId = userId, orderId = orderId, ready = readyOf(placed)).status shouldBe 200
        eventually { couponStatus(userId = userId, userCouponId = userCouponId) shouldBe "USED" }

        val cancelResponse = clientOf(userId)
            .withHeader("Idempotency-Key", UUID.randomUUID().toString())
            .post(
                path = "/api/v1/orders/$orderId/cancel",
                body = mapOf<String, Any?>(),
            )
        cancelResponse.status shouldBe 200
        cancelResponse.map["refund"] shouldBe 17_000
        val activeAttemptId = orderView(userId = userId, orderId = orderId)["activeAttemptId"] as String
        environment.fakePg.canceledAmount(activeAttemptId) shouldBe 17_000L

        eventually {
            orderView(userId = userId, orderId = orderId)["status"] shouldBe "CANCELED"
            couponStatus(userId = userId, userCouponId = userCouponId) shouldBe "ISSUED"
            notifications(userId).map { notification -> notification["type"] } shouldBe
                listOf("ORDER_PAID", "ORDER_CANCELED")
            notifications(userId).all { notification -> notification["status"] == "SENT" } shouldBe true
        }
        val deliveries = Http { environment.alimtalkUrl }.get("/deliveries").body as List<*>
        val messages = deliveries.filterIsInstance<Map<*, *>>().filter { delivery ->
            delivery["recipient"] ==
                "demo-user-$userId"
        }
        messages.map { delivery -> delivery["text"] }.toSet() shouldBe
            notifications(userId).map { notice -> notice["message"] }.toSet()
        messages.size shouldBe 2
        messages.map { it["messageId"] }.toSet().size shouldBe 2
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
                val server = directTo(serverIndex = index % environment.orderUrls.size, userId = userId)
                userId to placeOrder(userId = userId, productId = productId, quantity = 1, server = server)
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

        winners.forEach { (userId, response) ->
            val orderId = orderIdOf(response)
            confirm(userId = userId, orderId = orderId, ready = readyOf(response)).status shouldBe 200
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
        val placed = placeOrder(userId = userId, productId = productId, quantity = 1, userCouponId = userCouponId)
        val orderId = orderIdOf(placed)
        val ready = readyOf(placed)

        environment.fakePg.inject("TIMEOUT_AFTER_APPROVE")
        confirm(userId = userId, orderId = orderId, ready = ready).status shouldBe 202
        environment.fakePg.pendingFaults() shouldBe 0
        couponStatus(userId = userId, userCouponId = userCouponId) shouldBe "RESERVED"

        eventually(timeoutMillis = SCHEDULED_BATCH_TIMEOUT_MILLIS) {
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
        val orderId = orderIdOf(
            placeOrder(userId = userId, productId = productId, quantity = 2, userCouponId = userCouponId),
        )
        stock(productId) shouldBe 0
        couponStatus(userId = userId, userCouponId = userCouponId) shouldBe "RESERVED"

        movePaymentDeadlineToPast(orderId)

        eventually(timeoutMillis = SCHEDULED_BATCH_TIMEOUT_MILLIS) {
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

    private fun optionProduct(): HttpResult {
        return clientOf(operatorId).post(
            path = "/api/v1/products",
            body = mapOf(
                "name" to "5옵션 상품",
                "optionNames" to listOf("색상", "사이즈"),
                "skus" to listOf(
                    mapOf("firstOptionValue" to "빨강", "secondOptionValue" to "M", "price" to 10_000, "stock" to 5),
                    mapOf("firstOptionValue" to "파랑", "secondOptionValue" to "M", "price" to 12_000, "stock" to 5),
                ),
            ),
        )
    }

    @Test
    fun `앞문으로 옵션 상품을 만들고 두 SKU를 담아 결제한 뒤 한 SKU만 부분 취소하면 그 SKU 재고만 돌아온다`() {
        val userId = newUser()
        optionProduct().status shouldBe 200
        val created = optionProduct()
        created.status shouldBe 200
        val productId = (created.map["productId"] as Number).toLong()
        val (redMedium, blueMedium) = (created.map["skuIds"] as List<*>).map { skuId -> (skuId as Number).toLong() }
        (redMedium != productId && blueMedium != productId) shouldBe true
        listOf(redMedium to 1, blueMedium to 2).forEach { (skuId, quantity) ->
            clientOf(userId).post("/api/v1/cart/items/$skuId", mapOf("quantity" to quantity)).status shouldBe 200
        }

        val placed = placeCart(server = clientOf(userId), skuIdsToBuy = listOf(redMedium, blueMedium))
        val orderId = orderIdOf(placed)

        skuStock(redMedium) shouldBe 4
        skuStock(blueMedium) shouldBe 3
        val ready = readyOf(placed)
        ready.amount shouldBe 34_000L
        confirm(userId = userId, orderId = orderId, ready = ready).status shouldBe 200
        eventually { orderView(userId = userId, orderId = orderId)["status"] shouldBe "PAID" }
        @Suppress("UNCHECKED_CAST")
        val items = orderView(userId = userId, orderId = orderId)["items"] as List<Map<String, Any?>>
        items.map { item -> (item["skuId"] as Number).toLong() } shouldBe listOf(redMedium, blueMedium)
        items.map { item -> item["optionSummary"] } shouldBe listOf("색상: 빨강 / 사이즈: M", "색상: 파랑 / 사이즈: M")
        val redItemId = (items.first()["itemId"] as Number).toLong()

        val canceled = clientOf(userId)
            .withHeader("Idempotency-Key", UUID.randomUUID().toString())
            .post("/api/v1/orders/$orderId/cancel", mapOf("quantities" to mapOf("$redItemId" to 1)))

        canceled.status shouldBe 200
        skuStock(redMedium) shouldBe 5
        skuStock(blueMedium) shouldBe 3
        gateway.get("/api/v1/products/$productId").map["soldOut"] shouldBe false
        consistent()
    }

    private fun skuStock(skuId: Long): Int {
        return DriverManager.getConnection(environment.url("order_db"), "root", "root").use { connection ->
            connection.prepareStatement("SELECT available_quantity FROM skus WHERE id = ?").use { statement ->
                statement.setLong(1, skuId)
                statement.executeQuery().use { resultSet ->
                    resultSet.next()
                    resultSet.getInt(1)
                }
            }
        }
    }

    companion object {
        private const val PASSWORD = "password-1234"
        private const val SCHEDULED_BATCH_TIMEOUT_MILLIS = 60_000L

        private val users = AtomicLong(System.currentTimeMillis() % 1_000_000 * 1_000)
    }
}
