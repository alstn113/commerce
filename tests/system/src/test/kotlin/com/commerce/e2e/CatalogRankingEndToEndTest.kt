package com.commerce.e2e

import com.commerce.support.Http
import com.commerce.support.eventually
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.ints.shouldBeLessThan
import io.kotest.matchers.shouldBe
import org.apache.kafka.clients.admin.AdminClient
import org.junit.jupiter.api.Test
import java.sql.DriverManager
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class CatalogRankingEndToEndTest {
    private val environment = E2eEnv
    private val gateway = Http { environment.gatewayUrl }
    private val orderClient = Http { environment.orderUrls.first() }
    private val skuIds = ConcurrentHashMap<Long, Long>()

    @Test
    fun `결제한 상품이 인기 목록 위에 오르고 부분 취소로 내려가며 전체 취소로 사라진다`() {
        awaitRankingReady()
        val operator = signedUp(admin = true)
        val buyer = signedUp(admin = false)
        val leaderName = "${LEADER_STOCK}ranked-leader${System.nanoTime()}"
        val leader = createProduct(
            operator = operator,
            name = leaderName,
            price = LEADER_PRICE,
            stock = LEADER_STOCK,
        )
        val follower = createProduct(
            operator = operator,
            name = "${FOLLOWER_STOCK}ranked-follower${System.nanoTime()}",
            price = FOLLOWER_PRICE,
            stock = FOLLOWER_STOCK,
        )

        val leaderOrder = payOrder(buyer = buyer, productId = leader, quantity = LEADER_SOLD)
        payOrder(buyer = buyer, productId = follower, quantity = FOLLOWER_SOLD)

        eventually(timeoutMillis = RANKING_TIMEOUT_MILLIS) { rankedAhead(first = leader, second = follower) }
        popularItems().single { item -> productIdOf(item) == leader }.let { item ->
            item["name"] shouldBe leaderName
            item["price"] shouldBe LEADER_PRICE
        }

        val leaderItem = itemIdsOf(buyer, leaderOrder).single()
        cancel(buyer = buyer, orderId = leaderOrder, quantities = mapOf(leaderItem to LEADER_SOLD - LEADER_REMAINING))

        eventually(timeoutMillis = RANKING_TIMEOUT_MILLIS) { rankedAhead(first = follower, second = leader) }

        cancel(buyer = buyer, orderId = leaderOrder, quantities = null)

        eventually(timeoutMillis = RANKING_TIMEOUT_MILLIS) {
            popularIds() shouldNotContain leader
            popularIds() shouldContain follower
        }
        eventually {
            val consistency = orderClient.get("/dev/consistency").map
            consistency["stockMismatch"] shouldBe 0
            consistency["outboxFailed"] shouldBe 0
        }
    }

    @Test
    fun `결제와 취소를 반영한 인기 순서는 order의 판매 집계로 구한 순서와 같다`() {
        awaitRankingReady()
        val operator = signedUp(admin = true)
        val buyer = signedUp(admin = false)
        val first = createProduct(operator, "${AGGREGATE_STOCK}agg-first${System.nanoTime()}", 10_000, AGGREGATE_STOCK)
        val second =
            createProduct(operator, "${AGGREGATE_STOCK}agg-second${System.nanoTime()}", 20_000, AGGREGATE_STOCK)
        val third = createProduct(operator, "${AGGREGATE_STOCK}agg-third${System.nanoTime()}", 30_000, AGGREGATE_STOCK)

        val firstOrder = payOrder(buyer, first to 3, second to 1)
        val fullyCanceledOrder = payOrder(buyer, second to 2)
        payOrder(buyer, first to 2)
        payOrder(buyer, third to 4)
        cancel(buyer = buyer, orderId = firstOrder, quantities = mapOf(itemIdsOf(buyer, firstOrder).first() to 1))
        cancel(buyer = buyer, orderId = fullyCanceledOrder, quantities = null)

        val products = listOf(first, second, third)
        val sold = soldInOrder(products)
        sold shouldBe mapOf(first to 4L, second to 1L, third to 4L)
        val expected = products.sortedWith(
            compareByDescending<Long> { productId ->
                sold.getValue(productId)
            }.thenBy { it },
        )
        eventually(timeoutMillis = RANKING_TIMEOUT_MILLIS) {
            popularIds().filter { productId -> productId in products } shouldBe expected
        }
    }

    private fun awaitRankingReady() {
        eventually(timeoutMillis = RANKING_TIMEOUT_MILLIS) {
            rankingConsumerAssignedPartitions() shouldBe ORDER_EVENT_PARTITIONS
            gateway.get("/api/v1/catalog/popular?limit=$LIMIT").status shouldBe 200
        }
    }

    private fun soldInOrder(products: List<Long>): Map<Long, Long> {
        val now = Instant.now()
        val response = Http(headers = mapOf("X-Internal-Service-Token" to environment.internalServiceToken)) {
            environment.orderUrls.first()
        }.get("/internal/v1/product-sales/top?from=${now - SALES_WINDOW}&to=${now + SALES_WINDOW}&limit=$SALES_LIMIT")
        response.status shouldBe 200
        return (response.map["items"] as List<*>)
            .map { item -> item as Map<*, *> }
            .filter { item -> (item["productId"] as Number).toLong() in products }
            .associate { item -> (item["productId"] as Number).toLong() to (item["quantity"] as Number).toLong() }
    }

    private fun itemIdsOf(buyer: Http, orderId: Long): List<Long> {
        val items = buyer.get("/api/v1/orders/$orderId").map["items"] as List<*>
        return items.map { item -> ((item as Map<*, *>)["itemId"] as Number).toLong() }
    }

    private fun rankedAhead(first: Long, second: Long) {
        val ids = popularIds()
        ids shouldContain first
        ids shouldContain second
        ids.indexOf(first) shouldBeLessThan ids.indexOf(second)
    }

    private fun popularItems(): List<Map<*, *>> {
        val response = gateway.get("/api/v1/catalog/popular?limit=$LIMIT")
        response.status shouldBe 200
        return (response.map["items"] as List<*>).map { item -> item as Map<*, *> }
    }

    private fun popularIds(): List<Long> {
        return popularItems().map { item -> productIdOf(item) }
    }

    private fun productIdOf(item: Map<*, *>): Long {
        return (item["productId"] as Number).toLong()
    }

    private fun rankingConsumerAssignedPartitions(): Int {
        AdminClient.create(mapOf<String, Any>("bootstrap.servers" to environment.kafka.bootstrapServers)).use { admin ->
            val group = admin
                .describeConsumerGroups(listOf(RANKING_GROUP))
                .all()
                .get()
                .getValue(RANKING_GROUP)
            return group.members().sumOf { member -> member.assignment().topicPartitions().size }
        }
    }

    private fun createProduct(
        operator: Http,
        name: String,
        price: Long,
        stock: Int,
    ): Long {
        val response = operator.post(
            path = "/api/v1/products",
            body = mapOf("name" to name, "price" to price, "stock" to stock),
        )
        response.status shouldBe 200
        val productId = (response.map["productId"] as Number).toLong()
        skuIds[productId] = (response.map["skuIds"] as List<*>).single().let { skuId -> (skuId as Number).toLong() }
        return productId
    }

    private fun payOrder(buyer: Http, productId: Long, quantity: Int): Long {
        return payOrder(buyer, productId to quantity)
    }

    private fun payOrder(buyer: Http, vararg lines: Pair<Long, Int>): Long {
        lines.forEach { (productId, quantity) ->
            buyer
                .post(path = "/api/v1/cart/items/${skuIds.getValue(productId)}", body = mapOf("quantity" to quantity))
                .status shouldBe 200
        }
        val lineSkuIds = lines.map { line -> skuIds.getValue(line.first) }
        val checkout = buyer.post("/api/v1/checkouts", mapOf("skuIds" to lineSkuIds))
        checkout.status shouldBe 201
        val placed = buyer.post(
            path = "/api/v1/checkouts/${(checkout.map["checkoutId"] as Number).toLong()}/orders",
            body = mapOf("expectedAmount" to (checkout.map["payAmount"] as Number).toLong()),
        )
        placed.status shouldBe 200
        val orderId = (placed.map["orderId"] as Number).toLong()
        val attemptId = placed.map["attemptId"] as String
        val amount = (placed.map["amount"] as Number).toLong()
        val paymentKey = environment.fakePg.authenticate(attemptId = attemptId, amount = amount)
        val confirmed = buyer.post(
            path = "/api/v1/orders/$orderId/payments/confirm",
            body = mapOf("paymentKey" to paymentKey, "paymentAttemptId" to attemptId, "amount" to amount),
        )
        confirmed.status shouldBe 200
        return orderId
    }

    private fun cancel(buyer: Http, orderId: Long, quantities: Map<Long, Int>?) {
        buyer
            .withHeader("Idempotency-Key", UUID.randomUUID().toString())
            .post(path = "/api/v1/orders/$orderId/cancel", body = mapOf("quantities" to quantities))
            .status shouldBe 200
    }

    private fun signedUp(admin: Boolean): Http {
        val email = "ranking-${System.nanoTime()}@example.com"
        val registered = gateway.post(
            path = "/api/v1/users",
            body = mapOf("email" to email, "password" to PASSWORD, "name" to "랭킹"),
        )
        registered.status shouldBe 201
        if (admin) {
            val userId = (registered.map["userId"] as Number).toLong()
            DriverManager.getConnection(environment.url("user_db"), "root", "root").use { connection ->
                connection.prepareStatement("UPDATE users SET role = 'ADMIN' WHERE id = ?").use { statement ->
                    statement.setLong(1, userId)
                    statement.executeUpdate()
                }
            }
        }
        val login = gateway.post(path = "/api/v1/auth/tokens", body = mapOf("email" to email, "password" to PASSWORD))
        login.status shouldBe 200
        return gateway.withToken(login.map["accessToken"] as String)
    }

    companion object {
        private const val PASSWORD = "password-1234"
        private const val RANKING_GROUP = "catalog-ranking"
        private const val ORDER_EVENT_PARTITIONS = 3
        private const val RANKING_TIMEOUT_MILLIS = 60_000L
        private const val LIMIT = 50
        private const val LEADER_STOCK = 10
        private const val LEADER_SOLD = 9
        private const val LEADER_REMAINING = 3
        private const val LEADER_PRICE = 20_000L
        private const val FOLLOWER_STOCK = 8
        private const val FOLLOWER_SOLD = 7
        private const val FOLLOWER_PRICE = 10_000L
        private const val AGGREGATE_STOCK = 10
        private const val SALES_LIMIT = 500
        private val SALES_WINDOW: Duration = Duration.ofHours(1)
    }
}
