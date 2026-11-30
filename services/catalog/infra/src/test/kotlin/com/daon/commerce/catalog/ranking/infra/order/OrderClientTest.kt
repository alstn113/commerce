package com.daon.commerce.catalog.ranking.infra.order

import com.daon.commerce.catalog.ranking.infra.order.config.OrderClientProperties
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.io.File
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList

class OrderClientTest :
    DescribeSpec({
        val rootDirectory = generateSequence(File("").absoluteFile) { directory -> directory.parentFile }
            .first { directory -> File(directory, "settings.gradle.kts").exists() }
        val lookupFixture = File(
            rootDirectory,
            "tests/system/src/test/resources/contracts/order-internal-products/v1/lookup-response.json",
        ).readText()
        val queries = CopyOnWriteArrayList<String>()
        val tokens = CopyOnWriteArrayList<String?>()
        val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/internal/products") { exchange: HttpExchange ->
            queries += URLDecoder.decode(exchange.requestURI.rawQuery.orEmpty(), Charsets.UTF_8)
            tokens += exchange.requestHeaders.getFirst("X-Internal-Service-Token")
            val bytes = lookupFixture.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { stream -> stream.write(bytes) }
            exchange.close()
        }
        server.start()

        afterSpec { server.stop(0) }

        describe("랭킹 order 클라이언트") {
            it("상품 배치 조회는 order 계약 fixture를 읽고 ids와 서비스 토큰을 보낸다") {
                val client = OrderClient(
                    OrderClientProperties(
                        baseUrl = "http://localhost:${server.address.port}",
                        serviceToken = "service-token",
                    ),
                )

                val response = client.getProducts(listOf(101, 102))

                response.items.map { item -> item.productId } shouldBe listOf(101L, 102L)
                response.items.map { item -> item.name } shouldBe listOf("애플워치 SE 44mm", "무선 이어폰")
                response.items.map { item -> item.price } shouldBe listOf(299_000L, 59_000L)
                response.items.map { item -> item.status } shouldBe listOf("ON_SALE", "SUSPENDED")
                queries.single() shouldBe "ids=101,102"
                tokens.single() shouldBe "service-token"
            }
        }
    })
