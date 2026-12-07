package com.commerce.notification.infra.sender

import com.commerce.notification.application.exception.MessageDeliveryUnknownException
import com.commerce.notification.application.exception.MessageRejectedException
import com.commerce.notification.application.exception.MessageSendFailedException
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class SesMessageVendorClientTest {
    private val mapper = jacksonObjectMapper()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val url = "http://127.0.0.1:${server.address.port}"
    private val client = SesMessageVendorClient.local(url, "internal", "orders@commerce.test", url, mapper)
    private val calls = AtomicInteger()
    private val requests = CopyOnWriteArrayList<String>()
    private var authorization = ""
    private var requestMethod = ""
    private var hasIdempotencyKey = false
    private var responseStatus = 200
    private var userStatus = 200
    private var responseBody = """{"MessageId":"ses-id"}"""
    private var errorType = ""
    private var lostResponse = false

    init {
        server.createContext("/internal/v1/users/37/email") { exchange ->
            val authorized =
                exchange.requestHeaders.getFirst("X-Internal-Service-Token") == "internal" &&
                    exchange.requestMethod == "GET"
            reply(exchange, if (authorized) userStatus else 401, """{"email":"buyer@example.test"}""")
        }
        server.createContext("/v2/email/outbound-emails") { exchange ->
            requests += exchange.requestBody.bufferedReader().use { it.readText() }
            authorization = exchange.requestHeaders.getFirst("Authorization")
            requestMethod = exchange.requestMethod
            hasIdempotencyKey = exchange.requestHeaders.containsKey("Idempotency-Key")
            calls.incrementAndGet()
            if (lostResponse) {
                exchange.close()
            } else {
                exchange.responseHeaders.add("x-amzn-errortype", errorType)
                exchange.responseHeaders.add("Retry-After", "17")
                reply(exchange, responseStatus, responseBody)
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
    fun `가입 주소로 서명한 SES 단건 요청을 보내고 접수 ID를 돌려준다`() {
        sendReceipt() shouldBe "ses-id"
        requestMethod shouldBe "POST"
        authorization shouldContain "AWS4-HMAC-SHA256 Credential=local-access-key/"
        authorization shouldContain "/ap-northeast-2/ses/aws4_request"
        hasIdempotencyKey shouldBe false
        mapper.readTree(requests.single()) shouldBe mapper.readTree(
            """
            {
                "FromEmailAddress":"orders@commerce.test",
                "Destination":{"ToAddresses":["buyer@example.test"]},
                "Content":{"Simple":{
                    "Subject":{"Data":"주문 안내","Charset":"UTF-8"},
                    "Body":{"Text":{"Data":"결제 완료","Charset":"UTF-8"}}
                }}
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `429와 명시적 거절은 구분하고 SDK는 자동 재전송하지 않는다`() {
        responseStatus = 429
        errorType = "TooManyRequestsException"
        responseBody = """{"message":"throttled"}"""
        shouldThrow<MessageSendFailedException> { sendReceipt() }.retryAfter shouldBe Duration.ofSeconds(17)
        calls.get() shouldBe 1
        responseStatus = 400
        errorType = "MessageRejected"
        shouldThrow<MessageRejectedException> { sendReceipt() }
        calls.get() shouldBe 2
    }

    @Test
    fun `5xx와 접수 ID 누락 및 응답 유실은 결과 미확정으로 돌려주고 재전송하지 않는다`() {
        responseStatus = 503
        errorType = "ServiceUnavailable"
        responseBody = """{"message":"service unavailable"}"""
        shouldThrow<MessageDeliveryUnknownException> { sendReceipt() }
        responseStatus = 200
        responseBody = "{}"
        shouldThrow<MessageDeliveryUnknownException> { sendReceipt() }
        lostResponse = true
        shouldThrow<MessageDeliveryUnknownException> { sendReceipt() }
        calls.get() shouldBe 3
    }

    @Test
    fun `회원 조회 실패는 메일을 보내기 전 다시 시도할 수 있다`() {
        userStatus = 503
        shouldThrow<MessageSendFailedException> { sendReceipt() }
        calls.get() shouldBe 0
    }

    private fun sendReceipt(): String {
        return client.send(userId = 37, message = "결제 완료", idempotencyKey = "event-1")
    }

    private fun reply(exchange: HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray()
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { output -> output.write(bytes) }
    }
}
