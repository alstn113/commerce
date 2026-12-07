package com.commerce.notification.infra.sender

import com.commerce.notification.application.exception.MessageDeliveryUnknownException
import com.commerce.notification.application.exception.MessageRateLimitedException
import com.commerce.notification.application.exception.MessageRejectedException
import tools.jackson.core.JacksonException
import tools.jackson.databind.ObjectMapper
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration

class AlimtalkMessageVendorClient(private val baseUrl: String, private val objectMapper: ObjectMapper) :
    MessageVendorClient,
    AutoCloseable {
    private val timeout = Duration.ofSeconds(2)
    private val http = HttpClient.newBuilder().connectTimeout(timeout).build()

    override fun send(userId: Long, message: String, idempotencyKey: String): String {
        val body = objectMapper.writeValueAsString(
            mapOf("recipient" to "demo-user-$userId", "templateCode" to "ORDER_NOTICE", "text" to message),
        )
        val request = request("/messages")
            .header("Content-Type", "application/json")
            .header("Idempotency-Key", idempotencyKey)
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        val response = exchange(request)
        val status = response?.statusCode()
        when {
            status == 429 -> {
                val seconds = response
                    .headers()
                    .firstValue("Retry-After")
                    .orElse("")
                    .toLongOrNull() ?: 0
                throw MessageRateLimitedException("ALIMTALK_429", Duration.ofSeconds(seconds))
            }

            status != null && status in 400..499 -> throw MessageRejectedException("ALIMTALK_$status")
        }
        return acceptedMessageId(response) ?: findAcceptedMessage(idempotencyKey)
    }

    override fun close() {
        http.close()
    }

    private fun findAcceptedMessage(idempotencyKey: String): String {
        val key = URLEncoder.encode(idempotencyKey, StandardCharsets.UTF_8)
        val lookup = request("/messages/$key").GET().build()
        return acceptedMessageId(exchange(lookup)) ?: throw MessageDeliveryUnknownException("ALIMTALK_UNKNOWN")
    }

    private fun request(path: String): HttpRequest.Builder {
        return HttpRequest.newBuilder(URI.create("${baseUrl.trimEnd('/')}$path")).timeout(timeout)
    }

    private fun exchange(request: HttpRequest): HttpResponse<String>? {
        return try {
            http.send(request, HttpResponse.BodyHandlers.ofString())
        } catch (exception: InterruptedException) {
            Thread.currentThread().interrupt()
            throw MessageDeliveryUnknownException("ALIMTALK_INTERRUPTED")
        } catch (ignored: IOException) {
            null
        }
    }

    private fun acceptedMessageId(response: HttpResponse<String>?): String? {
        if (response == null || response.statusCode() !in 200..299) {
            return null
        }
        return try {
            objectMapper
                .readTree(response.body())
                .path("messageId")
                .stringValue()
                ?.takeIf { it.isNotBlank() }
        } catch (ignored: JacksonException) {
            null
        }
    }
}
