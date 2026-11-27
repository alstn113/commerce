package com.daon.commerce.catalog.ranking.infra

import com.daon.commerce.catalog.ranking.application.exception.OrderUnavailableException
import com.daon.commerce.catalog.ranking.infra.order.OrderClient
import com.daon.commerce.catalog.ranking.infra.order.config.OrderClientProperties
import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.Env
import com.daon.commerce.system.support.TestClock
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.core.env.Environment
import java.time.Duration

class OrderClientContractIT : AbstractIntegrationTest() {
    @Autowired lateinit var environment: Environment

    @Test
    fun `catalog 클라이언트는 order의 판매 집계 API 응답을 쪽 단위로 읽는다`() {
        val first = product(10_000)
        val second = product(20_000)
        pay(orderId = orderOf(1, first to 3, second to 1), userId = 1)
        pay(orderId = orderOf(2, first to 2), userId = 2)
        val orderClient = orderClient()
        val from = TestClock.instant().minus(Duration.ofHours(1))
        val to = TestClock.instant().plus(Duration.ofHours(1))

        val all = orderClient.getProductSales(from = from, to = to, cursor = null, pageOrders = 2_000)

        all.nextCursor shouldBe null
        all.items.associate { item -> item.productId to item.quantity } shouldBe mapOf(first to 5L, second to 1L)

        val pages = mutableListOf<List<Pair<Long, Long>>>()
        var cursor: String? = null
        do {
            val page = orderClient.getProductSales(from = from, to = to, cursor = cursor, pageOrders = 1)
            pages += page.items.map { item -> item.productId to item.quantity }
            cursor = page.nextCursor
        } while (cursor != null)

        pages.size shouldBe 3
        pages.last() shouldBe emptyList()
        pages
            .flatten()
            .groupBy { item -> item.first }
            .mapValues { (_, items) -> items.sumOf { item -> item.second } } shouldBe mapOf(first to 5L, second to 1L)
    }

    @Test
    fun `서비스 토큰이 틀리거나 order에 닿지 않으면 order를 쓸 수 없는 상태로 번역한다`() {
        val from = TestClock.instant().minus(Duration.ofHours(1))
        val to = TestClock.instant().plus(Duration.ofHours(1))

        shouldThrow<OrderUnavailableException> {
            orderClient(token = "wrong-token").getProductSales(from = from, to = to, cursor = null, pageOrders = 10)
        }
        shouldThrow<OrderUnavailableException> {
            orderClient(baseUrl = "http://localhost:1").getProductSales(
                from = from,
                to = to,
                cursor = null,
                pageOrders = 10,
            )
        }
    }

    private fun orderClient(
        baseUrl: String = "http://localhost:${environment.getRequiredProperty("local.server.port")}",
        token: String = Env.internalServiceToken,
    ): OrderClient {
        return OrderClient(OrderClientProperties(baseUrl = baseUrl, serviceToken = token))
    }
}
