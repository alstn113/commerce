package com.commerce.catalog.indexing.application

import com.commerce.catalog.CatalogIntegrationTest
import com.commerce.catalog.OrderStub.StubProduct
import com.commerce.catalog.ProductEvents
import com.commerce.catalog.indexing.application.exception.IndexUnavailableException
import com.commerce.support.eventually
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.opensearch.client.json.JsonData
import org.springframework.beans.factory.annotation.Autowired

class BootstrapReindexIT : CatalogIntegrationTest() {
    @Autowired lateinit var bootstrapReindexService: BootstrapReindexService

    @Test
    fun `기존 상품이 있는 DB와 빈 OpenSearch로 시작하면 사건이 없어도 기존 상품이 검색된다`() {
        deleteAllIndices()
        stubProducts(count = 3)

        val result = bootstrapReindexService()

        result?.scanned shouldBe 3
        val response = catalogApi.get("/api/v1/catalog/search?q=삼성전자")
        response.status shouldBe 200
        (response.map["items"] as List<*>).size shouldBe 3
    }

    @Test
    fun `라이브 인덱스가 이미 있으면 부트스트랩은 DB를 읽지 않는다`() {
        stubProducts(count = 3)

        bootstrapReindexService().shouldBeNull()

        orderStub.scanRequests.shouldBeEmpty()
    }

    @Test
    fun `라이브 인덱스가 없는 동안 온 사건은 인덱스를 만들지 않고 기다렸다가 부트스트랩 뒤에 반영된다`() {
        deleteAllIndices()
        stubProducts(count = 3)
        ProductEvents.sendEvent(productId = 2, version = 4, name = "삼성전자 노트북 2", price = 22_222)

        shouldThrow<IndexUnavailableException> {
            indexProducts(ProductEvents.record(productId = 9, version = 1))
        }
        catalogIndexNames().shouldBeEmpty()
        bootstrapReindexService()

        eventually {
            refreshProducts()
            versionOf(2) shouldBe 4
        }
        versionOf(1) shouldBe 3
        versionOf(3) shouldBe 3
    }

    private fun stubProducts(count: Int) {
        (1L..count.toLong()).forEach { id ->
            orderStub.put(StubProduct(productId = id, name = "삼성전자 노트북 $id", version = 3))
        }
    }

    private fun catalogIndexNames(): List<String> {
        return openSearchClient
            .indices()
            .get { request -> request.index("products*").ignoreUnavailable(true).allowNoIndices(true) }
            .result()
            .keys
            .toList()
    }

    private fun versionOf(productId: Long): Long {
        return openSearchClient
            .get({ request -> request.index("products").id(productId.toString()) }, JsonData::class.java)
            .version()!!
    }
}
