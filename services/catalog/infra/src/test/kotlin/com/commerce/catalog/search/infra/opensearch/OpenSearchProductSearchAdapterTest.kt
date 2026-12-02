package com.commerce.catalog.search.infra.opensearch

import com.commerce.catalog.common.infra.opensearch.config.OpenSearchProperties
import com.commerce.catalog.common.infra.opensearch.config.openSearchObjectMapper
import com.commerce.catalog.search.application.exception.InvalidCursorException
import com.commerce.catalog.search.application.exception.ProductSearchUnavailableException
import com.commerce.catalog.search.domain.FallbackReason
import com.commerce.catalog.search.domain.SearchCriteria
import com.commerce.catalog.search.domain.SearchCursor
import com.commerce.catalog.search.domain.SearchSort
import com.commerce.catalog.search.domain.SearchSource
import com.commerce.catalog.search.infra.opensearch.dto.ProductSource
import com.sun.net.httpserver.HttpServer
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.apache.hc.core5.http.HttpHost
import org.opensearch.client.json.jackson3.JacksonJsonpMapper
import org.opensearch.client.opensearch.OpenSearchClient
import org.opensearch.client.opensearch.core.SearchRequest
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5TransportBuilder
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

class OpenSearchProductSearchAdapterTest :
    DescribeSpec({
        it("유한하지 않은 관련도 점수는 검색 엔진을 호출하기 전에 커서 오류로 거절한다") {
            val openSearchClient = mockk<OpenSearchClient>()
            val searchClient = mockk<OpenSearchClient>()
            every { openSearchClient.withTransportOptions(any()) } returns searchClient
            val adapter = OpenSearchProductSearchAdapter(
                openSearchClient = openSearchClient,
                openSearchProperties = OpenSearchProperties(uri = "http://localhost:9200"),
                circuitBreakerRegistry = CircuitBreakerRegistry.ofDefaults(),
            )
            val criteria = SearchCriteria(
                keyword = "상품",
                category = null,
                minPrice = null,
                maxPrice = null,
                sort = SearchSort.RELEVANCE,
            )

            listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY).forEach { score ->
                val cursor = SearchCursor(
                    source = SearchSource.SEARCH,
                    queryHash = "query",
                    primary = score.toString(),
                    productId = 1L,
                )
                shouldThrow<InvalidCursorException> {
                    adapter.search(criteria = criteria, after = cursor, limit = 10)
                }
            }

            verify(exactly = 0) { searchClient.search(any<SearchRequest>(), ProductSource::class.java) }
        }

        it("실패 샤드가 있으면 상품이 들어 있는 200 응답도 검색 불가로 처리한다") {
            val failedShards = AtomicInteger()
            val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
            server.createContext("/products-visible/_search") { exchange ->
                val failed = failedShards.get()
                val body =
                    """
                    {"took":1,"timed_out":false,
                    "_shards":{"total":2,"successful":${2 - failed},"skipped":0,"failed":$failed},
                    "hits":{"max_score":null,"hits":[{"_index":"products-v1","_id":"1","sort":[1],
                    "_source":{"productId":1,"name":"상품","category":"sample","price":1000}}]}}
                    """.trimIndent().toByteArray(Charsets.UTF_8)
                exchange.requestBody.use { stream -> stream.readAllBytes() }
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { stream -> stream.write(body) }
                exchange.close()
            }
            server.start()
            try {
                val uri = "http://localhost:${server.address.port}"
                ApacheHttpClient5TransportBuilder
                    .builder(HttpHost.create(uri))
                    .setMapper(JacksonJsonpMapper(openSearchObjectMapper()))
                    .build()
                    .use { transport ->
                        val adapter = OpenSearchProductSearchAdapter(
                            openSearchClient = OpenSearchClient(transport),
                            openSearchProperties = OpenSearchProperties(
                                uri = uri,
                                searchTimeout = Duration.ofSeconds(2),
                            ),
                            circuitBreakerRegistry = CircuitBreakerRegistry.ofDefaults(),
                        )
                        val criteria = SearchCriteria(
                            keyword = "상품",
                            category = null,
                            minPrice = null,
                            maxPrice = null,
                            sort = SearchSort.NEWEST,
                        )
                        adapter.search(criteria = criteria, after = null, limit = 10).single().productId shouldBe 1L
                        failedShards.set(1)

                        val exception = shouldThrow<ProductSearchUnavailableException> {
                            adapter.search(criteria = criteria, after = null, limit = 10)
                        }
                        exception.reason shouldBe FallbackReason.ERROR
                    }
            } finally {
                server.stop(0)
            }
        }
    })
