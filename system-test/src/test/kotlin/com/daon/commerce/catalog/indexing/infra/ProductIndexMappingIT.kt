package com.daon.commerce.catalog.indexing.infra

import com.daon.commerce.catalog.indexing.application.port.ProductIndexPort
import com.daon.commerce.system.support.AbstractCatalogIntegrationTest
import com.daon.commerce.system.support.ProductEvents
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.opensearch.client.json.JsonData
import org.opensearch.client.opensearch._types.FieldValue
import org.opensearch.client.opensearch._types.OpenSearchException
import org.springframework.beans.factory.annotation.Autowired

class ProductIndexMappingIT : AbstractCatalogIntegrationTest() {
    @Autowired lateinit var productIndexPort: ProductIndexPort

    @Test
    fun `nori가 상품명을 형태소로 나누고 사용자 사전의 복합어를 함께 유지한다`() {
        productIndexPort.ensureLiveIndex()

        tokens("product_index", "삼성전자 노트북") shouldContainAll listOf("삼성전자", "삼성", "전자", "노트북")
        tokens("product_index", "애플워치") shouldContainAll listOf("애플워치", "애플", "워치")
        tokens("product_search", "애플워치") shouldContainExactly listOf("애플워치")
    }

    @Test
    fun `동의어는 색인 시점이 아니라 검색 시점에만 적용된다`() {
        productIndexPort.ensureLiveIndex()
        indexProducts(ProductEvents.record(productId = 1, name = "삼성전자 노트북"))

        tokens("product_index", "노트북") shouldNotContain "랩탑"
        tokens("product_search", "노트북") shouldContainAll listOf("노트북", "랩탑")
        search("products-visible", matchName = "랩탑") shouldContainExactly listOf("1")
        termHits("products-visible", field = "name", value = "랩탑") shouldBe 0
    }

    @Test
    fun `dynamic strict라 모르는 필드가 있는 문서는 색인이 거절된다`() {
        productIndexPort.ensureLiveIndex()

        val failure = shouldThrow<OpenSearchException> {
            openSearchClient.index<Map<String, Any>> { request ->
                request.index("products").id("1").document(mapOf("productId" to 1L, "unknownField" to "값"))
            }
        }

        failure.status() shouldBe 400
        failure.error().type() shouldBe "strict_dynamic_mapping_exception"
    }

    @Test
    fun `별칭 products-visible은 판매중 문서만 보여 주고 products는 모두 보여 준다`() {
        productIndexPort.ensureLiveIndex()
        indexProducts(
            ProductEvents.record(productId = 1, status = "ON_SALE"),
            ProductEvents.record(productId = 2, status = "SUSPENDED"),
            ProductEvents.record(productId = 3, status = "DELETED"),
            ProductEvents.record(productId = 4, status = "ALIEN"),
        )

        search("products-visible") shouldContainExactly listOf("1")
        search("products") shouldContainExactlyInAnyOrder listOf("1", "2", "3", "4")
    }

    @Test
    fun `인덱스는 샤드 하나와 설정한 레플리카 수로 만들어지고 별칭이 가리키는 인덱스는 하나다`() {
        productIndexPort.ensureLiveIndex()

        val live = checkNotNull(productIndexPort.liveIndexName())
        val settings = openSearchClient.indices().getSettings { request -> request.index(live) }.result().getValue(live)

        live shouldBe "products-v1"
        settings.settings()!!.index()!!.numberOfShards() shouldBe 1
        settings.settings()!!.index()!!.numberOfReplicas() shouldBe 0
        openSearchClient.indices().getAlias { request -> request.name("products-visible") }.result().keys
            .shouldContainExactly(live)
    }

    private fun tokens(
        analyzer: String,
        text: String,
    ): List<String> {
        return openSearchClient
            .indices()
            .analyze { request -> request.index("products").analyzer(analyzer).text(text) }
            .tokens()
            .map { token -> token.token() }
    }

    private fun search(
        alias: String,
        matchName: String? = null,
    ): List<String> {
        return openSearchClient
            .search(
                { request ->
                    request.index(alias).size(SEARCH_SIZE).query { query ->
                        if (matchName == null) {
                            query.matchAll { matchAll -> matchAll }
                        } else {
                            query.match { match -> match.field("name").query(FieldValue.of(matchName)) }
                        }
                    }
                },
                JsonData::class.java,
            ).hits()
            .hits()
            .map { hit -> hit.id()!! }
    }

    private fun termHits(
        alias: String,
        field: String,
        value: String,
    ): Long {
        return openSearchClient
            .search(
                { request ->
                    request.index(alias).query { query ->
                        query.term { term -> term.field(field).value(FieldValue.of(value)) }
                    }
                },
                JsonData::class.java,
            ).hits()
            .total()!!
            .value()
    }

    companion object {
        private const val SEARCH_SIZE = 20
    }
}
