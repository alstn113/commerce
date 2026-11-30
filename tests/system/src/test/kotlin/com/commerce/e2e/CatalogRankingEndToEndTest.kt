package com.commerce.e2e

import com.commerce.catalog.ranking.application.RebuildRankingService
import com.commerce.catalog.ranking.application.dto.RebuildRankingCommand
import com.commerce.catalog.ranking.application.dto.RebuildRankingResult
import com.commerce.system.support.Http
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.ints.shouldBeLessThan
import io.kotest.matchers.shouldBe
import org.apache.kafka.clients.admin.AdminClient
import org.junit.jupiter.api.Test
import java.sql.DriverManager
import java.util.concurrent.ConcurrentHashMap

class CatalogRankingEndToEndTest {
    private val environment = E2eEnv
    private val gateway = Http { environment.gatewayUrl }
    private val orderClient = Http { environment.orderUrls[1] }
    private val skuIds = ConcurrentHashMap<Long, Long>()

    @Test
    fun `결제한 상품이 인기 목록 위에 오르고 부분 취소로 내려가며 전체 취소로 사라진다`() {
        check(environment.catalogUrl.isNotBlank())
        eventually(timeoutMs = RANKING_TIMEOUT_MILLIS) {
            rankingConsumerAssignedPartitions() shouldBe ORDER_EVENT_PARTITIONS
            gateway.get("/api/v1/catalog/popular?limit=$LIMIT").status shouldBe 200
        }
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

        eventually(timeoutMs = RANKING_TIMEOUT_MILLIS) { rankedAhead(first = leader, second = follower) }
        popularItems().single { item -> productIdOf(item) == leader }.let { item ->
            item["name"] shouldBe leaderName
            item["price"] shouldBe LEADER_PRICE
        }

        cancel(buyer = buyer, orderId = leaderOrder, quantities = mapOf(leader to LEADER_SOLD - LEADER_REMAINING))

        eventually(timeoutMs = RANKING_TIMEOUT_MILLIS) { rankedAhead(first = follower, second = leader) }

        rebuildRanking() shouldBe RebuildRankingResult.REBUILT
        eventually(timeoutMs = RANKING_TIMEOUT_MILLIS) { rankedAhead(first = follower, second = leader) }

        cancel(buyer = buyer, orderId = leaderOrder, quantities = null)

        eventually(timeoutMs = RANKING_TIMEOUT_MILLIS) {
            popularIds() shouldNotContain leader
            popularIds() shouldContain follower
        }
        eventually {
            val consistency = orderClient.get("/dev/consistency").map
            consistency["stockMismatch"] shouldBe 0
            consistency["outboxFailed"] shouldBe 0
        }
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
            val group = admin.describeConsumerGroups(listOf(RANKING_GROUP)).all().get().getValue(RANKING_GROUP)
            return group.members().sumOf { member -> member.assignment().topicPartitions().size }
        }
    }

    private fun rebuildRanking(): RebuildRankingResult {
        val rebuildRankingService = environment.catalogContext.getBean(RebuildRankingService::class.java)
        return rebuildRankingService(RebuildRankingCommand())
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
        buyer
            .post(path = "/api/v1/cart/items/${skuIds.getValue(productId)}", body = mapOf("quantity" to quantity))
            .status shouldBe 200
        val orderId = (buyer.post("/api/v1/orders").map["orderId"] as Number).toLong()
        val prepared = buyer.post(
            path = "/api/v1/orders/$orderId/payments/prepare",
            body = mapOf<String, Any?>("userCouponId" to null),
        )
        prepared.status shouldBe 200
        val attemptId = prepared.map["attemptId"] as String
        val amount = (prepared.map["amount"] as Number).toLong()
        val paymentKey = orderClient
            .post(path = "/dev/toss/authenticate", body = mapOf("orderId" to attemptId, "amount" to amount))
            .map["paymentKey"]
        val confirmed = buyer.post(
            path = "/api/v1/orders/$orderId/payments/confirm",
            body = mapOf("paymentKey" to paymentKey, "paymentAttemptId" to attemptId, "amount" to amount),
        )
        confirmed.status shouldBe 200
        return orderId
    }

    private fun cancel(buyer: Http, orderId: Long, quantities: Map<Long, Int>?) {
        buyer.post(path = "/api/v1/orders/$orderId/cancel", body = mapOf("quantities" to quantities)).status shouldBe
            200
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
    }
}
