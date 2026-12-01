package com.commerce.catalog.search.infra.opensearch

import com.commerce.catalog.common.infra.opensearch.config.OpenSearchProperties
import com.commerce.catalog.common.infra.opensearch.config.openSearchObjectMapper
import com.commerce.catalog.search.application.exception.ProductSearchUnavailableException
import com.commerce.catalog.search.domain.FallbackReason
import com.commerce.catalog.search.domain.SearchCriteria
import com.commerce.catalog.search.domain.SearchSort
import com.sun.net.httpserver.HttpServer
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManagerBuilder
import org.apache.hc.core5.http.HttpHost
import org.apache.hc.core5.reactor.IOReactorConfig
import org.apache.hc.core5.util.Timeout
import org.opensearch.client.json.jackson3.JacksonJsonpMapper
import org.opensearch.client.opensearch.OpenSearchClient
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5TransportBuilder
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class OpenSearchConnectionWaitTest :
    DescribeSpec({
        val answer =
            """
            {"took":1,"timed_out":false,"_shards":{"total":1,"successful":1,"skipped":0,"failed":0},
            "hits":{"total":{"value":0,"relation":"eq"},"max_score":null,"hits":[]},
            "aggregations":{"max#lastOccurredAt":{"value":1.7E12}}}
            """.trimIndent().toByteArray(Charsets.UTF_8)
        val requests = AtomicInteger()
        val occupied = AtomicReference(CountDownLatch(1))
        val release = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/") { exchange ->
            if (requests.incrementAndGet() == 1) {
                occupied.get().countDown()
                release.await(30, TimeUnit.SECONDS)
            }
            exchange.responseHeaders.add("Content-Type", "application/json; charset=UTF-8")
            exchange.sendResponseHeaders(200, answer.size.toLong())
            exchange.responseBody.use { stream -> stream.write(answer) }
            exchange.close()
        }
        server.start()
        val uri = "http://localhost:${server.address.port}"
        val client = OpenSearchClient(
            ApacheHttpClient5TransportBuilder
                .builder(HttpHost.create(uri))
                .setMapper(JacksonJsonpMapper(openSearchObjectMapper()))
                .setHttpClientConfigCallback { builder ->
                    builder
                        .setConnectionManager(
                            PoolingAsyncClientConnectionManagerBuilder
                                .create()
                                .setMaxConnTotal(1)
                                .setMaxConnPerRoute(1)
                                .build(),
                        ).setIOReactorConfig(
                            IOReactorConfig.custom().setSelectInterval(Timeout.ofMilliseconds(50)).build(),
                        )
                }.setRequestConfigCallback { builder -> builder.setResponseTimeout(Timeout.ofMilliseconds(400)) }
                .build(),
        )
        val properties = OpenSearchProperties(
            uri = uri,
            searchTimeout = Duration.ofMillis(250),
            connectionRequestTimeout = Duration.ofMillis(100),
        )
        val occupant = Executors.newSingleThreadExecutor()

        beforeEach {
            requests.set(0)
            occupied.set(CountDownLatch(1))
            occupant.submit {
                runCatching { client.search({ request -> request.index("products") }, Void::class.java) }
            }
            occupied.get().await(10, TimeUnit.SECONDS) shouldBe true
        }

        afterSpec {
            release.countDown()
            occupant.shutdownNow()
            server.stop(0)
        }

        describe("연결 풀이 가득 찬 OpenSearch") {
            it("검색은 풀 차례를 기다리다 기한이 지나면 연결을 받지 않고 시간 초과 검색 불가로 실패한다") {
                val adapter = OpenSearchProductSearchAdapter(client, properties, CircuitBreakerRegistry.ofDefaults())
                val criteria = SearchCriteria(
                    keyword = "노트북",
                    category = null,
                    minPrice = null,
                    maxPrice = null,
                    sort = SearchSort.NEWEST,
                )

                val failure = shouldThrow<ProductSearchUnavailableException> { adapter.search(criteria, null, 5) }

                failure.reason shouldBe FallbackReason.TIMEOUT
            }

            it("색인 지연 조회도 연결을 받지 못하면 예외 없이 모른다고 답한다") {
                val adapter = OpenSearchIndexFreshnessAdapter(client, properties)

                adapter.lastIndexedOccurredAt().shouldBeNull()
            }
        }
    })
