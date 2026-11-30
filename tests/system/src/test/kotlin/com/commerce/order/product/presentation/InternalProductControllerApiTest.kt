package com.commerce.order.product.presentation

import com.commerce.order.config.InternalServiceAuthorizationManager.Companion.INTERNAL_SERVICE_TOKEN_HEADER
import com.commerce.order.product.application.dto.ChangeSkuCommand
import com.commerce.order.product.application.dto.DeleteSkuCommand
import com.commerce.order.product.application.dto.NewSku
import com.commerce.order.product.domain.SkuStatus
import com.commerce.system.support.AbstractApiTest
import com.commerce.system.support.Env
import com.commerce.system.support.Http
import com.commerce.system.support.HttpResult
import com.commerce.system.support.TestClock
import com.commerce.system.support.toTimestamp
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tools.jackson.module.kotlin.jacksonObjectMapper

class InternalProductControllerApiTest : AbstractApiTest() {
    private val internalApi: Http by lazy {
        orderApi.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, Env.internalServiceToken)
    }

    @Test
    fun `서비스 토큰이 없거나 틀린 호출은 401이고 JWT만으로는 403이며 토큰이 있어야 읽는다`() {
        val paths =
            listOf("/internal/v1/products?ids=1", "/internal/v1/products/scan", "/internal/v1/products/search?q=상품")

        paths.forEach { path ->
            orderApi.get(path).status shouldBe 401
            orderApi.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, "wrong").get(path).status shouldBe 401
            orderApi.asUser(1).get(path).status shouldBe 403
            orderApi.asAdmin().get(path).status shouldBe 403
            internalApi.get(path).status shouldBe 200
        }
    }

    @Test
    fun `ids는 100개까지만 받고 없거나 비면 400이다`() {
        val hundred = (1..100).joinToString(",")
        val overHundred = (1..101).joinToString(",")

        internalApi.get("/internal/v1/products?ids=$hundred").status shouldBe 200
        internalApi.get("/internal/v1/products?ids=$overHundred").status shouldBe 400
        internalApi.get("/internal/v1/products?ids=").status shouldBe 400
        internalApi.get("/internal/v1/products").status shouldBe 400
        internalApi.get("/internal/v1/products?ids=abc").status shouldBe 400
    }

    @Test
    fun `조회는 없는 id를 빼고 삭제와 판매중지 상품도 상태 그대로 재고와 함께 준다`() {
        val onSaleId = product(10_000, stock = 4)
        val suspendedId = product(20_000)
        val deletedId = product(30_000)
        orderApi.asAdmin().patch("/api/v1/products/$suspendedId", mapOf("status" to "SUSPENDED"))
        orderApi.asAdmin().delete("/api/v1/products/$deletedId")

        val response = internalApi.get("/internal/v1/products?ids=$deletedId,$onSaleId,987654,$suspendedId,$onSaleId")

        response.status shouldBe 200
        val items = items(response)
        val expectedIds = listOf(onSaleId, suspendedId, deletedId).map { id -> id.toInt() }
        items.map { item -> item["productId"] } shouldBe expectedIds
        items.map { item -> item["status"] } shouldBe listOf("ON_SALE", "SUSPENDED", "DELETED")
        items.first()["stock"] shouldBe 4
        items.first()["price"] shouldBe 10_000
        items.first()["version"] shouldBe 1
        items[1]["version"] shouldBe 2
    }

    @Test
    fun `순회는 삭제와 판매중지를 포함해 id 순서로 이어지고 끝나면 nextAfterId가 null이다`() {
        val ids = (1..5).map { index -> product(1_000L * index) }
        orderApi.asAdmin().patch("/api/v1/products/${ids[1]}", mapOf("status" to "SUSPENDED"))
        orderApi.asAdmin().delete("/api/v1/products/${ids[2]}")

        val first = internalApi.get("/internal/v1/products/scan?size=2")
        val second = internalApi.get("/internal/v1/products/scan?size=2&afterId=${first.map["nextAfterId"]}")
        val third = internalApi.get("/internal/v1/products/scan?size=2&afterId=${second.map["nextAfterId"]}")

        items(first).map { item -> item["productId"] } shouldBe ids.take(2).map { id -> id.toInt() }
        items(second).map { item -> item["status"] } shouldBe listOf("DELETED", "ON_SALE")
        items(third).map { item -> item["productId"] } shouldBe listOf(ids[4].toInt())
        third.map["nextAfterId"] shouldBe null
    }

    @Test
    fun `순회 크기는 2000까지만 받는다`() {
        internalApi.get("/internal/v1/products/scan?size=2000").status shouldBe 200
        internalApi.get("/internal/v1/products/scan?size=2001").status shouldBe 400
        internalApi.get("/internal/v1/products/scan?size=0").status shouldBe 400
        internalApi.get("/internal/v1/products/scan?afterId=-1").status shouldBe 400
    }

    @Test
    fun `DB 검색은 판매중이고 재고가 있는 상품만 두 방식 모두 최신순으로 준다`() {
        val oldest = product(10_000, name = "애플워치 SE")
        product(10_000, name = "애플워치 품절", stock = 0)
        val suspended = product(10_000, name = "애플워치 중지")
        val deleted = product(10_000, name = "애플워치 삭제")
        val newest = product(10_000, name = "스마트워치")
        product(10_000, name = "무선 이어폰")
        orderApi.asAdmin().patch("/api/v1/products/$suspended", mapOf("status" to "SUSPENDED"))
        orderApi.asAdmin().delete("/api/v1/products/$deleted")

        listOf("LIKE", "FULLTEXT").forEach { strategy ->
            val response = internalApi.get("/internal/v1/products/search?q=워치&strategy=$strategy")

            response.status shouldBe 200
            items(response).map { item -> item["productId"] } shouldBe listOf(newest, oldest).map { id -> id.toInt() }
        }
    }

    @Test
    fun `DB 검색은 카테고리와 가격 범위로 거르고 키 기반으로 이어진다`() {
        val first = product(10_000, name = "워치 하나", category = "cat-1")
        val second = product(20_000, name = "워치 둘", category = "cat-1")
        val third = product(30_000, name = "워치 셋", category = "cat-2")

        val byCategory = internalApi.get("/internal/v1/products/search?q=워치&category=cat-1")
        val byPrice = internalApi.get("/internal/v1/products/search?q=워치&minPrice=15000&maxPrice=25000")
        val paged = internalApi.get("/internal/v1/products/search?q=워치&size=2")
        val rest = internalApi.get("/internal/v1/products/search?q=워치&size=2&before=${paged.map["nextBefore"]}")

        items(byCategory).map { item -> item["productId"] } shouldBe listOf(second, first).map { id -> id.toInt() }
        items(byPrice).map { item -> item["productId"] } shouldBe listOf(second.toInt())
        items(paged).map { item -> item["productId"] } shouldBe listOf(third, second).map { id -> id.toInt() }
        paged.map["nextBefore"] shouldBe second.toInt()
        items(rest).map { item -> item["productId"] } shouldBe listOf(first.toInt())
        rest.map["nextBefore"] shouldBe null
    }

    @Test
    fun `두 글자 미만이거나 100자를 넘는 검색어와 크기 상한을 넘는 요청은 400이다`() {
        internalApi.get("/internal/v1/products/search?q=워").status shouldBe 400
        internalApi.get("/internal/v1/products/search").status shouldBe 400
        internalApi.get("/internal/v1/products/search?q=${"가".repeat(101)}").status shouldBe 400
        internalApi.get("/internal/v1/products/search?q=워치&size=51").status shouldBe 400
        internalApi.get("/internal/v1/products/search?q=워치&strategy=REGEX").status shouldBe 400
        internalApi.get("/internal/v1/products/search?q=${"가".repeat(100)}").status shouldBe 200
    }

    @Test
    fun `검색어의 와일드카드와 FULLTEXT 연산자는 글자 그대로 다루고 오류를 내지 않는다`() {
        product(10_000, name = "100% 면 티셔츠")
        product(10_000, name = "100년 면 티셔츠")

        val percent = internalApi.get("/internal/v1/products/search?q=0%&strategy=LIKE")
        val operators = internalApi.get("/internal/v1/products/search?q=\"+-<>()~*@&strategy=FULLTEXT")

        items(percent).size shouldBe 1
        operators.status shouldBe 200
        items(operators).size shouldBe 0
    }

    @Test
    fun `내부 응답은 계약 fixture와 같다`() {
        val now = TestClock.instant().toTimestamp()
        orderDatabase
            .sql(
                """
                INSERT INTO products(id, name, category, representative_amount, status, version, updated_at)
                VALUES (101, '애플워치 SE 44mm', 'cat-017', 299000, 'ON_SALE', 7, ?),
                       (102, '무선 이어폰', 'cat-003', 59000, 'SUSPENDED', 3, ?),
                       (103, '스마트워치 프리미엄', 'cat-017', 199000, 'ON_SALE', 1, ?)
                """.trimIndent(),
            ).params(now, now, now)
            .update()
        orderDatabase
            .sql(
                """
                INSERT INTO skus(product_id, price_amount, stock, status, product_status, updated_at)
                VALUES (101, 299000, 12, 'ON_SALE', 'ON_SALE', ?),
                       (102, 59000, 0, 'ON_SALE', 'SUSPENDED', ?),
                       (103, 199000, 5, 'ON_SALE', 'ON_SALE', ?)
                """.trimIndent(),
            ).params(now, now, now)
            .update()

        internalApi.get("/internal/v1/products?ids=101,102").body shouldBe fixture("lookup-response")
        internalApi.get("/internal/v1/products/scan?afterId=0&size=2").body shouldBe fixture("scan-response")
        internalApi.get("/internal/v1/products/search?q=워치&size=1").body shouldBe fixture("search-response")
    }

    @Test
    fun `다중 SKU 상품의 재고는 판매중 SKU의 합이고 가격은 대표가이며 폴백 검색은 재고가 있는 SKU가 하나라도 있으면 찾는다`() {
        val created = productWithSkus(
            name = "옵션 키보드",
            skus = listOf(
                NewSku(price = 30_000, stock = 4, firstOptionValue = "빨강", secondOptionValue = "M"),
                NewSku(price = 10_000, stock = 0, firstOptionValue = "파랑", secondOptionValue = "M"),
                NewSku(price = 20_000, stock = 5, firstOptionValue = "초록", secondOptionValue = "M"),
                NewSku(price = 5_000, stock = 9, firstOptionValue = "노랑", secondOptionValue = "M"),
            ),
        )
        val (red, _, green, yellow) = created.skuIds
        changeSkuService(ChangeSkuCommand(productId = created.productId, skuId = green, status = SkuStatus.SUSPENDED))
        deleteSkuService(DeleteSkuCommand(productId = created.productId, skuId = yellow))

        val lookup = items(internalApi.get("/internal/v1/products?ids=${created.productId}")).single()
        val searched = internalApi.get("/internal/v1/products/search?q=키보드&strategy=LIKE")

        lookup["stock"] shouldBe 4
        lookup["price"] shouldBe 10_000
        lookup["version"] shouldBe 3
        items(searched).map { item -> item["productId"] } shouldBe listOf(created.productId.toInt())
        items(internalApi.get("/internal/v1/products/search?q=키보드&strategy=LIKE&maxPrice=10000")).size shouldBe 1
        items(internalApi.get("/internal/v1/products/search?q=키보드&strategy=LIKE&minPrice=10001")).size shouldBe 0
        orderDatabase.sql("UPDATE skus SET stock = 0 WHERE id = ?").param(red).update()
        items(internalApi.get("/internal/v1/products/search?q=키보드&strategy=LIKE")).size shouldBe 0
        items(internalApi.get("/internal/v1/products?ids=${created.productId}")).single()["stock"] shouldBe 0
    }

    private fun items(response: HttpResult): List<Map<*, *>> {
        return (response.map["items"] as List<*>).map { item -> item as Map<*, *> }
    }

    private fun fixture(name: String): Any? {
        val text = checkNotNull(javaClass.getResource("/contracts/order-internal-products/v1/$name.json")).readText()
        return jacksonObjectMapper().readValue(text, Any::class.java)
    }
}
