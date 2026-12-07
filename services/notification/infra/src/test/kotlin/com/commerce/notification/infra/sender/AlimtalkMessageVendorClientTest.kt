package com.commerce.notification.infra.sender

import com.commerce.notification.application.exception.MessageDeliveryUnknownException
import com.commerce.notification.application.exception.MessageRateLimitedException
import com.sun.net.httpserver.HttpServer
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

class AlimtalkMessageVendorClientTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val client = AlimtalkMessageVendorClient("http://127.0.0.1:${server.address.port}", jacksonObjectMapper())
    private val requests = CopyOnWriteArrayList<String>()

    @Volatile
    private var rateLimited = false

    @Volatile
    private var accepted = true

    init {
        server.createContext("/messages") { exchange ->
            exchange.use {
                requests += "POST " + exchange.requestHeaders.getFirst("Idempotency-Key")
                exchange.requestBody.readAllBytes()
                if (rateLimited) {
                    exchange.responseHeaders.add("Retry-After", "17")
                    exchange.sendResponseHeaders(429, -1)
                }
            }
        }
        server.createContext("/messages/event-1") { exchange ->
            exchange.use {
                requests += "GET " + exchange.requestURI.path
                if (accepted) {
                    val body = """{"messageId":"alimtalk-1"}""".toByteArray()
                    exchange.sendResponseHeaders(200, body.size.toLong())
                    exchange.responseBody.write(body)
                } else {
                    exchange.sendResponseHeaders(404, -1)
                }
            }
        }
        server.start()
    }

    @AfterEach
    fun close() {
        client.close()
        server.stop(0)
    }

    @Test
    fun `응답이 끊기면 같은 키로 접수를 조회하고 다시 보내지 않는다`() {
        client.send(37, "결제 완료", "event-1") shouldBe "alimtalk-1"
        requests.toList() shouldBe listOf("POST event-1", "GET /messages/event-1")
    }

    @Test
    fun `접수 내역이 없거나 업체가 호출을 제한하면 각각 미확정과 재시도를 구분한다`() {
        accepted = false
        shouldThrow<MessageDeliveryUnknownException> { client.send(37, "결제 완료", "event-1") }
        rateLimited = true
        shouldThrow<MessageRateLimitedException> { client.send(37, "결제 완료", "event-1") }.retryAfter shouldBe
            Duration.ofSeconds(17)
        requests.toList() shouldBe listOf("POST event-1", "GET /messages/event-1", "POST event-1")
    }
}
