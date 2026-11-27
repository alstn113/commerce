package com.daon.commerce.catalog.ranking.infra

import com.daon.commerce.catalog.ranking.application.exception.OrderUnavailableException
import com.daon.commerce.catalog.ranking.infra.order.OrderClient
import com.daon.commerce.catalog.ranking.infra.order.config.OrderClientProperties
import com.daon.commerce.order.product.application.dto.ChangeProductCommand
import com.daon.commerce.order.product.domain.ProductStatus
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
    fun `catalog 클라이언트는 order의 상품 배치 조회 응답을 읽고 없는 상품은 응답에서 빠진다`() {
        val onSale = product(price = 10_000, name = "판매 중 상품")
        val suspended = product(price = 20_000, name = "판매 중지 상품")
        changeProductService(ChangeProductCommand(productId = suspended, status = ProductStatus.SUSPENDED))

        val response = orderClient().getProducts(listOf(onSale, suspended, MISSING_PRODUCT_ID))

        response.items.map { item -> item.productId } shouldBe listOf(onSale, suspended)
        response.items.map { item -> item.name } shouldBe listOf("판매 중 상품", "판매 중지 상품")
        response.items.map { item -> item.price } shouldBe listOf(10_000L, 20_000L)
        response.items.map { item -> item.status } shouldBe listOf("ON_SALE", "SUSPENDED")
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

    companion object {
        private const val MISSING_PRODUCT_ID = 999_999_999L
    }
}
