package com.commerce.order.payment.infra

import com.commerce.order.payment.infra.tosspayments.PgTimeoutException
import com.commerce.order.payment.infra.tosspayments.RestTossPaymentsClient
import com.commerce.order.payment.infra.tosspayments.TossPaymentsApiException
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.net.InetSocketAddress
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class RestTossPaymentsClientTest : FunSpec() {
    private val mapper = jacksonObjectMapper()

    init {
        test("결제 승인과 부분 취소에 키를 보내고 주문 ID와 결제 키 각각으로 조회한다") {
            val requests = mutableListOf<List<String>>()
            withServer({ exchange ->
                requests += listOf(
                    exchange.requestMethod,
                    exchange.requestURI.path,
                    exchange.requestHeaders.getFirst("Authorization"),
                    exchange.requestHeaders.getFirst("Idempotency-Key").orEmpty(),
                    exchange.requestBody.readAllBytes().decodeToString(),
                )
                exchange.send(200, PAYMENT)
            }) { client ->
                client.confirm("key", "order-id", 1000, "attempt").status shouldBe "DONE"
                client.getByOrderId("order-id")?.paymentKey shouldBe "key"
                client.getByPaymentKey("key")?.totalAmount shouldBe 1000
                client.cancel("key", "부분 취소", 400, "cancel-1")
            }
            requests.map { it.take(4) } shouldBe listOf(
                listOf("POST", "/v1/payments/confirm", BASIC_AUTH, "attempt"),
                listOf("GET", "/v1/payments/orders/order-id", BASIC_AUTH, ""),
                listOf("GET", "/v1/payments/key", BASIC_AUTH, ""),
                listOf("POST", "/v1/payments/key/cancel", BASIC_AUTH, "cancel-1"),
            )
            mapper.readTree(requests.first().last()) shouldBe
                mapper.readTree("""{"orderId":"order-id","amount":1000,"paymentKey":"key"}""")
            mapper.readTree(requests.last().last()) shouldBe
                mapper.readTree("""{"cancelReason":"부분 취소","cancelAmount":400}""")
        }

        test("단건 조회 응답이 멈추면 서버가 응답하기 전에 읽기 제한으로 중단한다") {
            val release = CountDownLatch(1)
            withServer({ exchange ->
                if (!release.await(10, TimeUnit.SECONDS)) {
                    exchange.send(200, PAYMENT)
                }
            }) { client ->
                try {
                    shouldThrow<PgTimeoutException> { client.getByPaymentKey("key") }
                } finally {
                    release.countDown()
                }
            }
        }

        test("조회 404 중 결제 없음만 빈 결과로 반환하고 429 및 비정상 본문을 보존한다") {
            withServer({ exchange ->
                when (exchange.requestURI.path.substringAfterLast('/')) {
                    "missing" -> exchange.send(404, """{"code":"NOT_FOUND_PAYMENT"}""")
                    "expired" -> exchange.send(404, """{"code":"NOT_FOUND_PAYMENT_SESSION"}""")
                    "wrong" -> exchange.send(404, """{"code":"NO_ROUTE"}""")
                    else -> exchange.send(429, "Too many requests")
                }
            }) { client ->
                client.getByOrderId("missing") shouldBe null
                client.getByPaymentKey("missing") shouldBe null
                shouldThrow<TossPaymentsApiException> { client.getByPaymentKey("expired") }.code shouldBe
                    "NOT_FOUND_PAYMENT_SESSION"
                shouldThrow<TossPaymentsApiException> { client.getByPaymentKey("wrong") }.code shouldBe "NO_ROUTE"
                shouldThrow<TossPaymentsApiException> { client.confirm("key", "id", 100, "idem") }.httpStatus shouldBe
                    429
            }
        }

        test("서울 시간 거래 커서와 매출일 정산 페이지를 끝까지 읽고 수수료를 합한다") {
            val queries = mutableListOf<String>()
            withServer({ exchange ->
                val query = exchange.requestURI.query
                queries += query
                val body = when {
                    exchange.requestURI.path == "/v1/transactions" && "startingAfter" !in query ->
                        (1..100).joinToString(",", "[", "]") { index ->
                            """{"orderId":"ord","paymentKey":"pk","transactionKey":"t$index",
                                "status":"DONE","amount":100,"transactionAt":"2026-01-02T09:30:00+09:00"}"""
                        }

                    "page=1" in query ->
                        (1..100).joinToString(",", "[", "]") { index ->
                            """{"paymentKey":"pk","orderId":"ord","transactionKey":"t$index",
                                "amount":100,"fees":[{"fee":3},{"fee":2}],"payOutAmount":95,"soldDate":"2026-01-02"}"""
                        }

                    else -> "[]"
                }
                exchange.send(200, body)
            }) { client ->
                val from = Instant.parse("2026-01-02T00:00:00Z")
                val to = Instant.parse("2026-01-02T01:00:00Z")
                client.transactions(from, to).size shouldBe 100
                val settlements = client.settlements(LocalDate.parse("2026-01-02"))
                settlements.size shouldBe 100
                settlements.first().fees shouldBe 5
            }
            val dates = "startDate=2026-01-02T09:00:00&endDate=2026-01-02T10:00:00&limit=100"
            val settlementDates = "startDate=2026-01-02&endDate=2026-01-03&dateType=soldDate"
            queries shouldBe listOf(
                dates,
                "$dates&startingAfter=t100",
                "$settlementDates&page=1&size=100",
                "$settlementDates&page=2&size=100",
            )
        }
    }

    private fun withServer(respond: (HttpExchange) -> Unit, test: (RestTossPaymentsClient) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange -> exchange.use(respond) }
        server.start()
        try {
            test(RestTossPaymentsClient("http://127.0.0.1:${server.address.port}", "local"))
        } finally {
            server.stop(0)
        }
    }

    private fun HttpExchange.send(status: Int, body: String) {
        val bytes = body.toByteArray()
        responseHeaders.add("Content-Type", "application/json")
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.write(bytes)
    }

    companion object {
        private const val BASIC_AUTH = "Basic bG9jYWw6"
        private const val PAYMENT = """{"paymentKey":"key","orderId":"order-id","status":"DONE",
            "totalAmount":1000,"balanceAmount":1000,"currency":"KRW"}"""
    }
}
