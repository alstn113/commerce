package com.commerce.catalog.common.infra.opensearch.config

import com.commerce.catalog.search.application.exception.ProductSearchUnavailableException
import com.commerce.catalog.search.domain.FallbackReason
import com.commerce.catalog.search.domain.SearchCriteria
import com.commerce.catalog.search.domain.SearchSort
import com.commerce.catalog.search.infra.opensearch.OpenSearchProductSearchAdapter
import com.sun.net.httpserver.HttpServer
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class OpenSearchClientConfigTest :
    DescribeSpec({
        val release = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/") { exchange ->
            release.await(30, TimeUnit.SECONDS)
            exchange.close()
        }
        server.start()
        val properties = OpenSearchProperties(
            uri = "http://localhost:${server.address.port}",
            searchTimeout = Duration.ofMillis(250),
        )
        val clientConfig = OpenSearchClientConfig()
        val transport = clientConfig.openSearchTransport(properties)
        val adapter = OpenSearchProductSearchAdapter(
            clientConfig.openSearchClient(transport),
            properties,
            CircuitBreakerRegistry.ofDefaults(),
        )

        afterSpec {
            release.countDown()
            transport.close()
            server.stop(0)
        }

        describe("OpenSearch 클라이언트") {
            it("응답이 없는 노드에 대한 검색은 반응기의 기본 확인 주기인 1초가 아니라 검색 제한 시간 가까이에서 실패한다") {
                val criteria = SearchCriteria(
                    keyword = "노트북",
                    category = null,
                    minPrice = null,
                    maxPrice = null,
                    sort = SearchSort.NEWEST,
                )
                val startedAt = System.nanoTime()

                val failure = shouldThrow<ProductSearchUnavailableException> { adapter.search(criteria, null, 5) }

                failure.reason shouldBe FallbackReason.TIMEOUT
                Duration.ofNanos(System.nanoTime() - startedAt) shouldBeLessThan Duration.ofMillis(700)
            }
        }
    })
