package com.commerce.catalog.common.infra

import com.commerce.catalog.common.infra.opensearch.config.OpenSearchClientConfig
import com.commerce.catalog.common.infra.opensearch.config.OpenSearchProperties
import com.commerce.support.Containers
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import jakarta.json.stream.JsonParser
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.opensearch.client.json.JsonpMapper
import org.opensearch.client.opensearch.OpenSearchClient
import org.opensearch.client.opensearch._types.FieldValue
import org.opensearch.client.opensearch._types.Refresh
import org.opensearch.client.opensearch._types.VersionType
import org.opensearch.client.opensearch._types.mapping.TypeMapping
import org.opensearch.client.opensearch.core.BulkResponse
import org.opensearch.client.opensearch.indices.IndexSettings
import java.io.StringReader

class OpenSearchClientSmokeIT {
    private val openSearchClient: OpenSearchClient = OpenSearchClientConfig().let { config ->
        config.openSearchClient(config.openSearchTransport(OpenSearchProperties(uri = Containers.openSearchUrl)))
    }

    @BeforeEach
    fun deleteAllIndices() {
        val indexNames = openSearchClient
            .indices()
            .get { request -> request.index("*") }
            .result()
            .keys
            .filter { indexName -> !indexName.startsWith(".") }
        if (indexNames.isNotEmpty()) {
            openSearchClient.indices().delete { request -> request.index(indexNames) }
        }
    }

    @Test
    fun `nori 분석기로 만든 인덱스에서 상품명이 형태소로 나뉜다`() {
        createIndex("smoke-v1")

        val tokens = openSearchClient
            .indices()
            .analyze { request -> request.index("smoke-v1").analyzer("product_index").text("삼성전자 노트북") }
            .tokens()
            .map { token -> token.token() }

        tokens shouldContain "삼성"
        tokens shouldContain "노트북"
    }

    @Test
    fun `외부 버전이 같거나 낮은 색인은 409로 거절되고 높은 버전은 반영된다`() {
        createIndex("smoke-v1")

        indexDocument(version = 5, name = "삼성전자 노트북").errors() shouldBe false
        val sameVersion = indexDocument(version = 5, name = "삼성전자 노트북 프로")
        val higherVersion = indexDocument(version = 6, name = "삼성전자 노트북 프로")

        sameVersion.items().single().status() shouldBe 409
        higherVersion.errors() shouldBe false
        search("프로") shouldBe listOf("1")
    }

    @Test
    fun `색인한 문서를 형태소와 동의어로 검색한다`() {
        createIndex("smoke-v1")
        indexDocument(version = 1, name = "삼성전자 노트북")

        search("랩탑") shouldBe listOf("1")
        search("전자") shouldBe listOf("1")
        search("스마트워치") shouldBe emptyList()
    }

    @Test
    fun `alias 교체는 한 요청으로 옛 인덱스를 떼고 새 인덱스를 붙인다`() {
        createIndex("smoke-v1")
        createIndex("smoke-v2")
        openSearchClient.indices().putAlias { request -> request.index("smoke-v1").name("smoke") }

        openSearchClient.indices().updateAliases { request ->
            request
                .actions { action -> action.remove { remove -> remove.index("smoke-v1").alias("smoke") } }
                .actions { action -> action.add { add -> add.index("smoke-v2").alias("smoke") } }
        }

        openSearchClient
            .indices()
            .getAlias { request -> request.name("smoke") }
            .result()
            .keys
            .shouldContainExactly("smoke-v2")
    }

    private fun createIndex(name: String) {
        val mapper = openSearchClient._transport().jsonpMapper()
        val settings = IndexSettings._DESERIALIZER.deserialize(parserOf(INDEX_SETTINGS, mapper), mapper)
        val mappings = TypeMapping._DESERIALIZER.deserialize(parserOf(INDEX_MAPPINGS, mapper), mapper)
        openSearchClient.indices().create { request -> request.index(name).settings(settings).mappings(mappings) }
    }

    private fun parserOf(json: String, mapper: JsonpMapper): JsonParser {
        return mapper.jsonProvider().createParser(StringReader(json))
    }

    private fun indexDocument(version: Long, name: String): BulkResponse {
        return openSearchClient.bulk { request ->
            request
                .refresh(Refresh.True)
                .operations { operation ->
                    operation.index<Map<String, Any>> { index ->
                        index
                            .index("smoke-v1")
                            .id("1")
                            .version(version)
                            .versionType(VersionType.External)
                            .document(mapOf("productId" to 1L, "name" to name, "status" to "ON_SALE"))
                    }
                }
        }
    }

    private fun search(text: String): List<String> {
        return openSearchClient
            .search(
                { request ->
                    request
                        .index("smoke-v1")
                        .query { query -> query.match { match -> match.field("name").query(FieldValue.of(text)) } }
                },
                Map::class.java,
            ).hits()
            .hits()
            .map { hit -> hit.id()!! }
    }

    companion object {
        private val INDEX_SETTINGS =
            """
            {
              "number_of_shards": 1,
              "number_of_replicas": 0,
              "analysis": {
                "tokenizer": {
                  "product_nori_index": {"type": "nori_tokenizer", "decompound_mode": "mixed"},
                  "product_nori_search": {"type": "nori_tokenizer", "decompound_mode": "none"}
                },
                "filter": {
                  "product_pos": {"type": "nori_part_of_speech"},
                  "product_synonym": {"type": "synonym_graph", "synonyms": ["노트북, 랩탑"]}
                },
                "analyzer": {
                  "product_index": {
                    "type": "custom",
                    "tokenizer": "product_nori_index",
                    "filter": ["lowercase", "product_pos"]
                  },
                  "product_search": {
                    "type": "custom",
                    "tokenizer": "product_nori_search",
                    "filter": ["lowercase", "product_pos", "product_synonym"]
                  }
                }
              }
            }
            """.trimIndent()

        private val INDEX_MAPPINGS =
            """
            {
              "dynamic": "strict",
              "properties": {
                "productId": {"type": "long"},
                "name": {"type": "text", "analyzer": "product_index", "search_analyzer": "product_search"},
                "status": {"type": "keyword"}
              }
            }
            """.trimIndent()
    }
}
