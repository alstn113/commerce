package com.commerce.catalog.ranking.infra.order

import com.commerce.catalog.ranking.application.exception.OrderUnavailableException
import com.commerce.catalog.ranking.infra.order.config.OrderClientProperties
import com.commerce.support.Contracts
import com.commerce.support.InternalService
import com.commerce.support.StubHttpServer
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

class OrderClientContractIT {
    @BeforeEach
    fun clearRequests() {
        salesQueries.clear()
        lookupQueries.clear()
    }

    @Test
    fun `catalog 클라이언트는 order의 판매 집계 응답을 fixture와 같은 모양으로 쪽 단위로 읽는다`() {
        val orderClient = orderClient()

        val first = orderClient.getProductSales(from = FROM, to = TO, cursor = null, pageOrders = PAGE_ORDERS)
        val cursor = checkNotNull(first.nextCursor)
        val last = orderClient.getProductSales(from = FROM, to = TO, cursor = cursor, pageOrders = PAGE_ORDERS)

        first.items.map { item -> item.productId to item.quantity } shouldBe listOf(101L to 4L, 102L to 2L)
        last.items.map { item -> item.productId to item.quantity } shouldBe listOf(101L to 1L)
        last.nextCursor shouldBe null
        salesQueries.map { query -> query["from"] } shouldBe listOf(FROM.toString(), FROM.toString())
        salesQueries.map { query -> query["to"] } shouldBe listOf(TO.toString(), TO.toString())
        salesQueries.map { query -> query["pageOrders"] } shouldBe listOf("2", "2")
        salesQueries.map { query -> query["cursor"] } shouldBe listOf(null, cursor)
    }

    @Test
    fun `catalog 클라이언트는 order의 상품 배치 조회 응답을 fixture와 같은 모양으로 읽는다`() {
        val response = orderClient().getProducts(listOf(101, 102))

        response.items.map { item -> item.productId } shouldBe listOf(101L, 102L)
        response.items.map { item -> item.name } shouldBe listOf("애플워치 SE 44mm", "무선 이어폰")
        response.items.map { item -> item.price } shouldBe listOf(299_000L, 59_000L)
        response.items.map { item -> item.status } shouldBe listOf("ON_SALE", "SUSPENDED")
        lookupQueries.map { query -> query["ids"] } shouldBe listOf("101,102")
    }

    @Test
    fun `서비스 토큰이 틀리거나 order에 닿지 않으면 order를 쓸 수 없는 상태로 번역한다`() {
        shouldThrow<OrderUnavailableException> {
            orderClient(token = "wrong-token").getProductSales(from = FROM, to = TO, cursor = null, pageOrders = 10)
        }
        shouldThrow<OrderUnavailableException> {
            orderClient(baseUrl = "http://localhost:1").getProductSales(
                from = FROM,
                to = TO,
                cursor = null,
                pageOrders = 10,
            )
        }
        order.rejectedTokens.get() shouldBe 1
    }

    private fun orderClient(baseUrl: String = order.url, token: String = InternalService.TOKEN): OrderClient {
        return OrderClient(OrderClientProperties(baseUrl = baseUrl, serviceToken = token))
    }

    companion object {
        private const val PAGE_ORDERS = 2
        private val FROM = Instant.parse("2026-11-26T02:00:00Z")
        private val TO = Instant.parse("2026-11-26T04:00:00Z")
        private val salesQueries = CopyOnWriteArrayList<Map<String, String>>()
        private val lookupQueries = CopyOnWriteArrayList<Map<String, String>>()

        // 왜: 제공자(order)의 응답 대신 계약 fixture를 그대로 내주는 서버. 서비스 토큰은 서버가 확인함
        private val order = StubHttpServer("order-contract").also { server ->
            server.route("/internal/v1/product-sales") { exchange ->
                val query = server.queryOf(exchange)
                salesQueries += query
                val fixture = if (query.containsKey("cursor")) "sales-last-response" else "sales-response"
                server.send(exchange, 200, Contracts.fixture("order-internal-product-sales/v1/$fixture.json"))
            }
            server.route("/internal/v1/products") { exchange ->
                lookupQueries += server.queryOf(exchange)
                server.send(exchange, 200, Contracts.fixture("order-internal-products/v1/lookup-response.json"))
            }
            server.start()
        }

        @JvmStatic
        @AfterAll
        fun stop() {
            order.close()
        }
    }
}
