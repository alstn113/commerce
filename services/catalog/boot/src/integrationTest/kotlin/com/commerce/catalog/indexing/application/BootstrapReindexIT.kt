package com.commerce.catalog.indexing.application

import com.commerce.catalog.CatalogIntegrationTest
import com.commerce.catalog.ProductEvents
import com.commerce.catalog.common.application.exception.ProductSourceUnavailableException
import com.commerce.catalog.indexing.application.exception.IndexUnavailableException
import com.commerce.support.eventually
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

class BootstrapReindexIT : CatalogIntegrationTest() {
    @Autowired lateinit var bootstrapReindexService: BootstrapReindexService

    @Test
    fun `기존 상품이 있는 DB와 빈 OpenSearch로 시작하면 사건이 없어도 기존 상품이 검색된다`() {
        deleteAllIndices()
        stubProducts(count = 3, nameOf = { id -> "삼성전자 노트북 $id" })

        val result = bootstrapReindexService()

        result?.scanned shouldBe 3
        val response = catalogApi.get("/api/v1/catalog/search?q=삼성전자")
        response.status shouldBe 200
        (response.map["items"] as List<*>).size shouldBe 3
    }

    @Test
    fun `라이브 인덱스가 이미 있으면 부트스트랩은 DB를 읽지 않는다`() {
        stubProducts(count = 3, nameOf = { id -> "삼성전자 노트북 $id" })

        bootstrapReindexService().shouldBeNull()

        orderStub.scanRequests.shouldBeEmpty()
    }

    @Test
    fun `두 번째 페이지에서 적재가 실패하면 별칭을 열지 않고 다음 실행에서 처음부터 읽는다`() {
        deleteAllIndices()
        stubProducts(count = 101, nameOf = { id -> "삼성전자 노트북 $id" })
        orderStub.scanFailsFromPage = 2

        shouldThrow<ProductSourceUnavailableException> { bootstrapReindexService() }

        productIndex.liveIndexName().shouldBeNull()
        indexNames("products*").shouldBeEmpty()
        orderStub.scanRequests.toList() shouldBe listOf(0L, 100L)

        orderStub.scanFailsFromPage = Int.MAX_VALUE
        val result = bootstrapReindexService()

        result?.scanned shouldBe 101
        orderStub.scanRequests.toList() shouldBe listOf(0L, 100L, 0L, 100L)
        versionOf(101) shouldBe 3
    }

    @Test
    fun `첫 색인 전에 온 가격 변경이 별칭 연결 뒤 가격 필터 검색에 반영됩니다`() {
        deleteAllIndices()
        stubProducts(count = 3, nameOf = { id -> "삼성전자 노트북 $id" })
        val updated = orderStub.products.getValue(2L)
        orderStub.put(updated.copy(price = 25_000))
        ProductEvents.sendEvent(productId = 2, version = 4, name = updated.name, price = 20_000)

        shouldThrow<IndexUnavailableException> {
            indexProducts(ProductEvents.record(productId = 9, version = 1))
        }
        indexNames("products*").shouldBeEmpty()
        bootstrapReindexService()
        orderStub.put(updated.copy(price = 20_000, version = 4))

        eventually {
            val response = catalogApi.get("/api/v1/catalog/search?q=삼성전자&maxPrice=22000")
            response.status shouldBe 200
            response.map["source"] shouldBe "SEARCH"
            val items = response.map["items"] as List<*>
            val item = items.filterIsInstance<Map<*, *>>().singleOrNull { row ->
                (row["productId"] as Number).toLong() == 2L
            }
            (item?.get("price") as? Number)?.toLong() shouldBe 20_000L
            versionOf(2) shouldBe 4
        }
        orderStub.searchRequests.shouldBeEmpty()
        versionOf(1) shouldBe 3
        versionOf(3) shouldBe 3
    }
}
