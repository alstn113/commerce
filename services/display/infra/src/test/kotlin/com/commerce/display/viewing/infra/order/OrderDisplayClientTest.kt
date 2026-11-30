package com.commerce.display.viewing.infra.order

import com.commerce.display.viewing.infra.order.config.OrderDisplayProperties
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Duration

class OrderDisplayClientTest :
    DescribeSpec({
        val order = StubOrderServer()
        val client = OrderDisplayClient(
            OrderDisplayProperties(
                baseUrl = order.url,
                serviceToken = "token-1",
                connectTimeout = Duration.ofMillis(300),
                readTimeout = Duration.ofMillis(300),
            ),
        )

        beforeEach {
            order.status = 200
            order.delayMillis = 0
            order.tokens.clear()
            order.queries.clear()
        }

        afterSpec { order.close() }

        describe("order 전시 상품 조회") {
            it("서비스 토큰과 ids를 실어 보내고 응답을 카드로 바꾼다") {
                order.body =
                    """
                    {"items":[
                      {"productId":42,"name":"애플워치","price":299000,"status":"ON_SALE","purchasable":true,"version":8},
                      {"productId":43,"name":"충전 패드","price":9900,"status":"SUSPENDED","purchasable":false,"version":3,"extra":1}
                    ]}
                    """.trimIndent()

                val cards = client.getProducts(listOf(42, 43, 99)).items.map { item -> item.toCard() }

                order.tokens.single() shouldBe "token-1"
                order.queries.single() shouldBe "ids=42,43,99"
                cards.map { card -> card.productId } shouldBe listOf(42L, 43L)
                cards.map { card -> card.onSale } shouldBe listOf(true, false)
                cards.map { card -> card.purchasable } shouldBe listOf(true, false)
                cards.first().price shouldBe 299_000
            }

            it("503 PRODUCT_READ_BUSY는 BUSY, PRODUCT_READ_TIMEOUT은 TIMEOUT, 그 밖의 오류는 ERROR다") {
                fun kindOfFailure(status: Int, body: String): OrderLookupKind {
                    order.status = status
                    order.body = body
                    return shouldThrow<OrderDisplayCallException> { client.getProducts(listOf(1)) }.kind
                }

                kindOfFailure(503, """{"code":"PRODUCT_READ_BUSY"}""") shouldBe OrderLookupKind.BUSY
                kindOfFailure(503, """{"code":"PRODUCT_READ_TIMEOUT"}""") shouldBe OrderLookupKind.TIMEOUT
                kindOfFailure(500, """{"code":"INTERNAL_SERVER_ERROR"}""") shouldBe OrderLookupKind.ERROR
                kindOfFailure(401, """{"code":"UNAUTHORIZED"}""") shouldBe OrderLookupKind.ERROR
            }

            it("읽기 기한을 넘기면 TIMEOUT이다") {
                order.body = """{"items":[]}"""
                order.delayMillis = 1_000

                shouldThrow<OrderDisplayCallException> { client.getProducts(listOf(1)) }.kind shouldBe
                    OrderLookupKind.TIMEOUT
            }

            it("본문을 못 읽거나 연결할 수 없으면 ERROR다") {
                order.body = "not json"
                shouldThrow<OrderDisplayCallException> { client.getProducts(listOf(1)) }.kind shouldBe
                    OrderLookupKind.ERROR

                val unreachable = OrderDisplayClient(OrderDisplayProperties("http://localhost:1", "token-1"))
                shouldThrow<OrderDisplayCallException> { unreachable.getProducts(listOf(1)) }.kind shouldBe
                    OrderLookupKind.ERROR
            }
        }
    })
