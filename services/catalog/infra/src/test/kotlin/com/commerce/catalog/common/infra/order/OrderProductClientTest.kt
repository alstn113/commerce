package com.commerce.catalog.common.infra.order

import com.commerce.catalog.common.application.exception.ProductSourceUnavailableException
import com.commerce.catalog.search.application.dto.FallbackSearchQuery
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.io.File
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class OrderProductClientTest :
    DescribeSpec({
        val rootDirectory = generateSequence(File("").absoluteFile) { directory -> directory.parentFile }
            .first { directory -> File(directory, "settings.gradle.kts").exists() }

        fun fixture(name: String): String {
            return File(rootDirectory, "tests/support/src/main/resources/contracts/order-internal-products/v1/$name")
                .readText()
        }

        val queries = CopyOnWriteArrayList<String>()
        val tokens = CopyOnWriteArrayList<String?>()
        val bodies = mutableMapOf(
            "/internal/v1/products" to fixture("lookup-response.json"),
            "/internal/v1/products/scan" to fixture("scan-response.json"),
            "/internal/v1/products/search" to fixture("search-response.json"),
        )
        var status = 200
        val slowGate = CountDownLatch(1)
        var slow = false
        val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/internal/v1/products") { exchange: HttpExchange ->
            queries += exchange.requestURI.rawQuery.orEmpty()
            tokens += exchange.requestHeaders.getFirst("X-Internal-Service-Token")
            if (slow) {
                slowGate.await(2, TimeUnit.SECONDS)
            }
            val bytes = bodies.getValue(exchange.requestURI.path).toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { stream -> stream.write(bytes) }
            exchange.close()
        }
        server.start()
        val baseUrl = "http://localhost:${server.address.port}"

        fun client(readTimeout: Duration = Duration.ofSeconds(2)): OrderProductClient {
            return OrderProductClient(
                baseUrl = baseUrl,
                serviceToken = "service-token",
                connectTimeout = Duration.ofMillis(500),
                readTimeout = readTimeout,
            )
        }

        beforeEach {
            queries.clear()
            tokens.clear()
            status = 200
            slow = false
        }

        afterSpec {
            slowGate.countDown()
            server.stop(0)
        }

        describe("order 내부 상품 API 클라이언트") {
            it("재확인·스캔·검색 응답 fixture를 읽고 서비스 토큰을 싣는다") {
                val lookup = client().lookup(listOf(101, 102))
                val scan = client().scan(afterId = 0, size = 1_000)
                val search = client().search(
                    FallbackSearchQuery(
                        keyword = "스마트워치",
                        category = null,
                        minPrice = null,
                        maxPrice = null,
                        before = null,
                        size = 20,
                    ),
                )

                lookup.items.map { item -> item.productId } shouldBe listOf(101L, 102L)
                lookup.items.first().stock shouldBe 12L
                lookup.items.last().status shouldBe "SUSPENDED"
                scan.nextAfterId shouldBe 102
                search.items.single().productId shouldBe 103
                search.nextBefore shouldBe 103
                tokens.toSet() shouldBe setOf("service-token")
                queries.first() shouldBe "ids=101,102"
                queries[1] shouldBe "afterId=0&size=1000"
                queries[2].split("&").map { it.substringBefore("=") }.toSet() shouldBe setOf("q", "size")
            }

            it("검색어의 예약 문자는 인코딩되어 하나의 q 값으로만 전달된다") {
                client().search(
                    FallbackSearchQuery(
                        keyword = "a&size=1 b+c",
                        category = "cat-001",
                        minPrice = 100,
                        maxPrice = 900,
                        before = 55,
                        size = 20,
                    ),
                )

                val query = queries.single()
                query.contains("q=a%26size%3D1%20b%2Bc") shouldBe true
                query.contains("category=cat-001") shouldBe true
                query.contains("minPrice=100&maxPrice=900&before=55&size=20") shouldBe true
            }

            it("2xx가 아닌 응답은 사용 불가 예외로 바꾼다") {
                status = 503

                shouldThrow<ProductSourceUnavailableException> { client().lookup(listOf(1)) }
            }

            it("응답이 읽기 제한 시간보다 늦으면 사용 불가 예외로 바꾼다") {
                slow = true

                shouldThrow<ProductSourceUnavailableException> {
                    client(readTimeout = Duration.ofMillis(100)).lookup(listOf(1))
                }
            }

            it("연결할 수 없으면 사용 불가 예외로 바꾼다") {
                val unreachable = OrderProductClient(
                    baseUrl = "http://localhost:1",
                    serviceToken = "service-token",
                    connectTimeout = Duration.ofMillis(200),
                    readTimeout = Duration.ofMillis(200),
                )

                shouldThrow<ProductSourceUnavailableException> { unreachable.lookup(listOf(1)) }
            }
        }
    })
