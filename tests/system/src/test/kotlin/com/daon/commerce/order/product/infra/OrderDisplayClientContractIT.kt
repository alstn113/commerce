package com.daon.commerce.order.product.infra

import com.daon.commerce.display.viewing.infra.order.OrderDisplayCallException
import com.daon.commerce.display.viewing.infra.order.OrderDisplayClient
import com.daon.commerce.display.viewing.infra.order.OrderLookupKind
import com.daon.commerce.display.viewing.infra.order.config.OrderDisplayProperties
import com.daon.commerce.display.viewing.infra.order.dto.OrderDisplayProductsResponse
import com.daon.commerce.order.product.application.dto.ChangeProductCommand
import com.daon.commerce.order.product.domain.ProductStatus
import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.Env
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.core.env.Environment
import tools.jackson.module.kotlin.jacksonObjectMapper

class OrderDisplayClientContractIT : AbstractIntegrationTest() {
    @Autowired lateinit var environment: Environment

    @Test
    fun `display 클라이언트는 order의 전시 상품 응답을 fixture와 같은 모양으로 읽는다`() {
        val onSale = product(price = 299_000, stock = 5, name = "애플워치 SE 44mm")
        val soldOut = product(price = 9_900, stock = 0, name = "무선 충전 패드")
        val suspended = product(price = 20_000, name = "판매 중지 상품")
        changeProductService(ChangeProductCommand(productId = suspended, status = ProductStatus.SUSPENDED))

        val response = client().getProducts(listOf(onSale, soldOut, suspended, MISSING_PRODUCT_ID))

        val cards = response.items.map { item -> item.toCard() }
        cards.map { card -> card.productId } shouldBe listOf(onSale, soldOut, suspended)
        cards.map { card -> card.onSale } shouldBe listOf(true, true, false)
        cards.map { card -> card.purchasable } shouldBe listOf(true, false, false)
        cards.first().price shouldBe 299_000
        fixtureKeys() shouldBe setOf("productId", "name", "price", "status", "purchasable", "version")
    }

    @Test
    fun `fixture를 그대로 읽는다`() {
        val parsed = jacksonObjectMapper().readValue(fixtureText(), OrderDisplayProductsResponse::class.java)

        parsed.items.map { item -> item.toCard().purchasable } shouldBe listOf(true, false)
        parsed.items.map { item -> item.toCard().productId } shouldBe listOf(42L, 43L)
    }

    @Test
    fun `서비스 토큰이 틀리면 ERROR로 번역한다`() {
        shouldThrow<OrderDisplayCallException> {
            client(token = "wrong-token").getProducts(listOf(1))
        }.kind shouldBe OrderLookupKind.ERROR
    }

    private fun client(token: String = Env.internalServiceToken): OrderDisplayClient {
        val port = environment.getRequiredProperty("local.server.port")
        return OrderDisplayClient(OrderDisplayProperties(baseUrl = "http://localhost:$port", serviceToken = token))
    }

    private fun fixtureText(): String {
        return checkNotNull(javaClass.getResourceAsStream(FIXTURE)).readAllBytes().toString(Charsets.UTF_8)
    }

    private fun fixtureKeys(): Set<String> {
        return jacksonObjectMapper().readTree(fixtureText()).get("items").get(0).propertyNames().toSet()
    }

    companion object {
        private const val FIXTURE = "/contracts/order-internal-display-products/v1/lookup-response.json"
        private const val MISSING_PRODUCT_ID = 987_654L
    }
}
