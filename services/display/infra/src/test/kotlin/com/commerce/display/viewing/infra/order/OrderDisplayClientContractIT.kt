package com.commerce.display.viewing.infra.order

import com.commerce.display.viewing.infra.order.config.OrderDisplayProperties
import com.commerce.display.viewing.infra.order.dto.OrderDisplayProductsResponse
import com.commerce.support.Contracts
import com.commerce.support.InternalService
import com.commerce.support.StubHttpServer
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import tools.jackson.module.kotlin.jacksonObjectMapper

class OrderDisplayClientContractIT {
    @Test
    fun `display 클라이언트는 order의 전시 상품 응답을 fixture와 같은 모양으로 읽는다`() {
        val response = client().getProducts(listOf(PRODUCT_ID, SOLD_OUT_PRODUCT_ID))

        val cards = response.items.map { item -> item.toCard() }
        cards.map { card -> card.productId } shouldBe listOf(PRODUCT_ID, SOLD_OUT_PRODUCT_ID)
        cards.map { card -> card.onSale } shouldBe listOf(true, true)
        cards.map { card -> card.purchasable } shouldBe listOf(true, false)
        cards.first().price shouldBe 299_000
        fixtureKeys() shouldBe setOf("productId", "name", "price", "status", "purchasable", "version")
    }

    @Test
    fun `fixture를 그대로 읽는다`() {
        val parsed = jacksonObjectMapper().readValue(fixtureText(), OrderDisplayProductsResponse::class.java)

        parsed.items.map { item -> item.toCard().purchasable } shouldBe listOf(true, false)
        parsed.items.map { item -> item.toCard().productId } shouldBe listOf(PRODUCT_ID, SOLD_OUT_PRODUCT_ID)
    }

    @Test
    fun `서비스 토큰이 틀리면 ERROR로 번역한다`() {
        shouldThrow<OrderDisplayCallException> {
            client(token = "wrong-token").getProducts(listOf(1))
        }.kind shouldBe OrderLookupKind.ERROR
    }

    private fun client(token: String = InternalService.TOKEN): OrderDisplayClient {
        return OrderDisplayClient(OrderDisplayProperties(baseUrl = order.url, serviceToken = token))
    }

    private fun fixtureText(): String {
        return Contracts.fixture(FIXTURE)
    }

    private fun fixtureKeys(): Set<String> {
        return jacksonObjectMapper()
            .readTree(fixtureText())
            .get("items")
            .get(0)
            .propertyNames()
            .toSet()
    }

    companion object {
        private const val FIXTURE = "order-internal-display-products/v1/lookup-response.json"
        private const val PRODUCT_ID = 42L
        private const val SOLD_OUT_PRODUCT_ID = 43L

        // 왜: 제공자(order)의 응답 대신 계약 fixture를 그대로 내주는 서버. 서비스 토큰은 서버가 확인함
        private val order = StubHttpServer("order-display-contract").also { server ->
            server.route("/internal/v1/display/products") { exchange ->
                server.send(exchange, 200, Contracts.fixture(FIXTURE))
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
