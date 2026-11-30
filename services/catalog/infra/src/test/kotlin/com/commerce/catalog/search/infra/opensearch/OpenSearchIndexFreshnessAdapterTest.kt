package com.commerce.catalog.search.infra.opensearch

import com.commerce.catalog.common.infra.opensearch.config.OpenSearchProperties
import com.commerce.catalog.common.infra.opensearch.config.openSearchObjectMapper
import com.sun.net.httpserver.HttpServer
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import org.apache.hc.core5.http.HttpHost
import org.opensearch.client.json.jackson3.JacksonJsonpMapper
import org.opensearch.client.opensearch.OpenSearchClient
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5TransportBuilder
import java.net.InetSocketAddress
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class OpenSearchIndexFreshnessAdapterTest :
    DescribeSpec({
        val body =
            """
            {"took":1,"timed_out":false,"_shards":{"total":1,"successful":1,"skipped":0,"failed":0},
            "hits":{"total":{"value":0,"relation":"eq"},"max_score":null,"hits":[]},
            "aggregations":{"max#lastOccurredAt":{"value":1.7E12}}}
            """.trimIndent()
        val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        val serverExecutor = Executors.newCachedThreadPool()
        server.executor = serverExecutor
        server.createContext("/") { exchange ->
            val reply = when (exchange.requestURI.path) {
                "/partial/products/_search" -> body.replace(
                    oldValue = """"total":1,"successful":1,"skipped":0,"failed":0""",
                    newValue = """"total":2,"successful":1,"skipped":0,"failed":1""",
                )

                "/timeout/products/_search" -> body.replace(
                    oldValue = """"timed_out":false""",
                    newValue = """"timed_out":true""",
                )

                else -> body
            }.toByteArray(Charsets.UTF_8)
            exchange.requestBody.use { stream -> stream.readAllBytes() }
            exchange.responseHeaders.add("Content-Type", "application/json; charset=UTF-8")
            exchange.sendResponseHeaders(200, reply.size.toLong())
            exchange.responseBody.use { stream -> stream.write(reply) }
            exchange.close()
        }
        server.start()
        val uri = "http://localhost:${server.address.port}"

        afterSpec {
            server.stop(0)
            serverExecutor.shutdownNow()
        }

        describe("색인 지연 조회") {
            it("최댓값이 있어도 검색 시간이 초과되거나 실패 샤드가 있으면 색인 시각을 알 수 없다") {
                listOf("/timeout", "/partial").forEach { pathPrefix ->
                    ApacheHttpClient5TransportBuilder
                        .builder(HttpHost.create(uri))
                        .setPathPrefix(pathPrefix)
                        .setMapper(JacksonJsonpMapper(openSearchObjectMapper()))
                        .build()
                        .use { transport ->
                            val adapter = OpenSearchIndexFreshnessAdapter(
                                openSearchClient = OpenSearchClient(transport),
                                openSearchProperties = OpenSearchProperties(
                                    uri = uri,
                                    searchTimeout = Duration.ofSeconds(2),
                                ),
                            )
                            adapter.lastIndexedOccurredAt() shouldBe null
                        }
                }
            }

            it("검색 응답의 최댓값을 마지막으로 색인한 사건 시각으로 읽는다") {
                val client = OpenSearchClient(
                    ApacheHttpClient5TransportBuilder
                        .builder(HttpHost.create(uri))
                        .setMapper(JacksonJsonpMapper(openSearchObjectMapper()))
                        .build(),
                )
                val adapter = OpenSearchIndexFreshnessAdapter(client, OpenSearchProperties(uri = uri))

                adapter.lastIndexedOccurredAt() shouldBe Instant.ofEpochMilli(1_700_000_000_000)
            }
        }
    })
