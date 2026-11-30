package com.commerce.catalog.indexing.infra.opensearch

import com.commerce.catalog.common.infra.opensearch.config.OpenSearchProperties
import com.commerce.catalog.common.infra.opensearch.config.openSearchObjectMapper
import com.commerce.catalog.indexing.application.exception.IndexOverloadedException
import com.commerce.catalog.indexing.application.exception.IndexUnavailableException
import com.commerce.catalog.indexing.domain.ProductDocument
import com.commerce.catalog.indexing.infra.kafka.config.IndexingProperties
import com.sun.net.httpserver.HttpServer
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.apache.hc.core5.http.HttpHost
import org.opensearch.client.json.jackson3.JacksonJsonpMapper
import org.opensearch.client.opensearch.OpenSearchClient
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5TransportBuilder
import java.net.InetSocketAddress
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList

class OpenSearchProductIndexAdapterTest :
    DescribeSpec({
        data class Reply(val status: Int, val body: String)

        val requestBodies = CopyOnWriteArrayList<String>()
        val replies = ConcurrentLinkedQueue<Reply>()
        val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/_bulk") { exchange ->
            requestBodies += exchange.requestBody.readAllBytes().toString(Charsets.UTF_8)
            val reply = checkNotNull(replies.poll()) { "no reply prepared" }
            val bytes = reply.body.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json; charset=UTF-8")
            exchange.sendResponseHeaders(reply.status, bytes.size.toLong())
            exchange.responseBody.use { stream -> stream.write(bytes) }
            exchange.close()
        }
        server.start()
        val uri = "http://localhost:${server.address.port}"

        fun adapter(retryAttempts: Int): OpenSearchProductIndexAdapter {
            val transport = ApacheHttpClient5TransportBuilder
                .builder(HttpHost.create(uri))
                .setMapper(JacksonJsonpMapper(openSearchObjectMapper()))
                .build()
            return OpenSearchProductIndexAdapter(
                openSearchClient = OpenSearchClient(transport),
                openSearchProperties = OpenSearchProperties(
                    uri = uri,
                    bulkRetryAttempts = retryAttempts,
                    bulkRetryInitialBackoff = Duration.ofMillis(1),
                    bulkRetryMaxBackoff = Duration.ofMillis(2),
                ),
                indexingProperties = IndexingProperties(),
                clock = Clock.systemUTC(),
            )
        }

        fun document(productId: Long): ProductDocument {
            return ProductDocument(
                productId = productId,
                version = 3,
                name = "상품 $productId",
                category = "cat-001",
                price = 1_000,
                status = "ON_SALE",
                occurredAt = Instant.parse("2026-11-27T01:02:03Z"),
            )
        }

        fun item(productId: Long, status: Int): String {
            val error = if (status >= 400) {
                ""","error":{"type":"es_rejected_execution_exception","reason":"queue full"}"""
            } else {
                ""","_version":3,"result":"created""""
            }
            return """{"index":{"_index":"products-v1","_id":"$productId","status":$status$error}}"""
        }

        fun bulkReply(vararg items: String): Reply {
            return Reply(200, """{"took":1,"errors":true,"items":[${items.joinToString(",")}]}""")
        }

        beforeEach {
            requestBodies.clear()
            replies.clear()
        }

        afterSpec { server.stop(0) }

        describe("bulk 색인 결과 처리") {
            it("429 항목만 백오프로 다시 보내고 나머지는 다시 보내지 않는다") {
                replies += bulkReply(item(1, 201), item(2, 429), item(3, 201))
                replies += bulkReply(item(2, 201))

                val outcome = adapter(retryAttempts = 3).index(listOf(document(1), document(2), document(3)))

                outcome.indexed shouldBe 3
                outcome.stale shouldBe 0
                requestBodies.size shouldBe 2
                requestBodies[0] shouldContain "\"_id\":\"1\""
                requestBodies[1] shouldContain "\"_id\":\"2\""
                requestBodies[1] shouldNotContain "\"_id\":\"1\""
                requestBodies[1] shouldNotContain "\"_id\":\"3\""
            }

            it("version 충돌 409는 성공으로 세고 다시 보내지 않는다") {
                replies +=
                    bulkReply(
                        item(1, 409).replace("es_rejected_execution_exception", "version_conflict_engine_exception"),
                    )

                val outcome = adapter(retryAttempts = 3).index(listOf(document(1)))

                outcome.stale shouldBe 1
                outcome.indexed shouldBe 0
                requestBodies.size shouldBe 1
            }

            it("429가 재시도 횟수를 넘도록 계속되면 배치를 실패시켜 오프셋을 넘기지 않게 한다") {
                repeat(3) { replies += bulkReply(item(1, 429)) }

                shouldThrow<IndexOverloadedException> { adapter(retryAttempts = 2).index(listOf(document(1))) }

                requestBodies.size shouldBe 3
            }

            it("요청 전체가 429로 거절되어도 전체를 다시 보낸다") {
                replies += Reply(
                    429,
                    """{"error":{"root_cause":[{"type":"es_rejected_execution_exception","reason":"queue full"}],""" +
                        """"type":"es_rejected_execution_exception","reason":"queue full"},"status":429}""",
                )
                replies += bulkReply(item(1, 201))

                val outcome = adapter(retryAttempts = 3).index(listOf(document(1)))

                outcome.indexed shouldBe 1
                requestBodies.size shouldBe 2
            }

            it("400 항목은 거절된 문서로 돌려주고 나머지는 계속 색인한다") {
                replies += bulkReply(
                    item(1, 201),
                    item(2, 400).replace("es_rejected_execution_exception", "strict_dynamic_mapping_exception"),
                )

                val outcome = adapter(retryAttempts = 3).index(listOf(document(1), document(2)))

                outcome.indexed shouldBe 1
                outcome.rejectedProductIds shouldBe listOf(2L)
                requestBodies.size shouldBe 1
            }

            it("5xx 항목이나 서버 오류는 OpenSearch 장애로 보고 예외를 던진다") {
                replies += bulkReply(item(1, 503))
                replies += Reply(500, """{"error":{"type":"exception","reason":"boom"},"status":500}""")

                shouldThrow<IndexUnavailableException> { adapter(retryAttempts = 3).index(listOf(document(1))) }
                shouldThrow<IndexUnavailableException> { adapter(retryAttempts = 3).index(listOf(document(1))) }
            }
        }
    })
