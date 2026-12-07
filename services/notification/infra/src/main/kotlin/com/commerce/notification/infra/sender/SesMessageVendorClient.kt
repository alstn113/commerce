package com.commerce.notification.infra.sender

import com.commerce.notification.application.exception.MessageDeliveryUnknownException
import com.commerce.notification.application.exception.MessageRejectedException
import com.commerce.notification.application.exception.MessageSendFailedException
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider
import software.amazon.awssdk.core.exception.SdkClientException
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.retries.StandardRetryStrategy
import software.amazon.awssdk.services.sesv2.SesV2Client
import software.amazon.awssdk.services.sesv2.SesV2ClientBuilder
import software.amazon.awssdk.services.sesv2.model.SesV2Exception
import tools.jackson.core.JacksonException
import tools.jackson.databind.ObjectMapper
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

class SesMessageVendorClient private constructor(
    private val ses: SesV2Client,
    private val userBaseUrl: String,
    private val serviceToken: String,
    private val from: String,
    private val objectMapper: ObjectMapper,
) : MessageVendorClient,
    AutoCloseable {
    private val users = HttpClient
        .newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(TIMEOUT)
        .build()

    override fun send(userId: Long, message: String, idempotencyKey: String): String {
        val address = recipient(userId)
        try {
            val response = ses.sendEmail { send ->
                send
                    .fromEmailAddress(from)
                    .destination { recipient -> recipient.toAddresses(address) }
                    .content { content ->
                        content.simple { email ->
                            email
                                .subject { subject -> subject.data("주문 안내").charset("UTF-8") }
                                .body { body -> body.text { text -> text.data(message).charset("UTF-8") } }
                        }
                    }
            }
            return response.messageId()?.takeIf { id -> id.isNotBlank() }
                ?: throw MessageDeliveryUnknownException("SES_MESSAGE_ID_MISSING")
        } catch (exception: SesV2Exception) {
            val status = exception.statusCode()
            if (status == RATE_LIMITED || exception.isThrottlingException) {
                val seconds = exception
                    .awsErrorDetails()
                    ?.sdkHttpResponse()
                    ?.firstMatchingHeader("Retry-After")
                    ?.orElse("")
                    ?.toLongOrNull() ?: 0
                val delay = Duration.ofSeconds(seconds.coerceIn(0, MAX_DELAY_SECONDS))
                throw MessageSendFailedException("SES_THROTTLED", delay)
            }
            if (status in CLIENT_ERRORS && status != REQUEST_TIMEOUT) {
                throw MessageRejectedException("SES_$status")
            }
            throw MessageDeliveryUnknownException("SES_$status")
        } catch (ignored: SdkClientException) {
            throw MessageDeliveryUnknownException("SES_REQUEST_UNCONFIRMED")
        }
    }

    private fun recipient(userId: Long): String {
        val request = HttpRequest
            .newBuilder(URI.create("${userBaseUrl.trimEnd('/')}/internal/v1/users/$userId/email"))
            .timeout(TIMEOUT)
            .header("X-Internal-Service-Token", serviceToken)
            .GET()
            .build()
        val response = try {
            users.send(request, HttpResponse.BodyHandlers.ofString())
        } catch (ignored: IOException) {
            throw MessageSendFailedException("USER_IO")
        } catch (ignored: InterruptedException) {
            Thread.currentThread().interrupt()
            throw MessageSendFailedException("USER_INTERRUPTED")
        }
        val status = response.statusCode()
        if (status != HTTP_OK) {
            if (status == RATE_LIMITED || status == REQUEST_TIMEOUT || status >= SERVER_ERROR) {
                throw MessageSendFailedException("USER_$status")
            }
            throw MessageRejectedException("USER_$status")
        }
        try {
            return objectMapper
                .readTree(response.body())
                ?.get("email")
                ?.stringValue()
                ?.takeIf { email -> email.isNotBlank() }
                ?: throw MessageSendFailedException("USER_INVALID_RESPONSE")
        } catch (ignored: JacksonException) {
            throw MessageSendFailedException("USER_INVALID_RESPONSE")
        }
    }

    override fun close() {
        ses.close()
        users.close()
    }

    companion object {
        private val TIMEOUT = Duration.ofSeconds(2)
        private const val HTTP_OK = 200
        private const val REQUEST_TIMEOUT = 408
        private const val RATE_LIMITED = 429
        private const val SERVER_ERROR = 500
        private const val MAX_DELAY_SECONDS = 86_400L
        private val CLIENT_ERRORS = 400..499

        fun regional(
            userBaseUrl: String,
            serviceToken: String,
            from: String,
            region: String,
            objectMapper: ObjectMapper,
        ): SesMessageVendorClient {
            val ses = clientBuilder(Region.of(region)).build()
            return SesMessageVendorClient(ses, userBaseUrl, serviceToken, from, objectMapper)
        }

        fun local(
            userBaseUrl: String,
            serviceToken: String,
            from: String,
            endpoint: String,
            objectMapper: ObjectMapper,
        ): SesMessageVendorClient {
            val uri = URI.create(endpoint)
            require(uri.scheme == "http" && uri.host in setOf("127.0.0.1", "localhost", "[::1]")) {
                "가짜 SES 서버는 루프백 주소로 설정해 주세요."
            }
            val credentials = AwsBasicCredentials.create("local-access-key", "local-secret-key")
            val ses = clientBuilder(Region.AP_NORTHEAST_2)
                .endpointOverride(uri)
                .credentialsProvider(StaticCredentialsProvider.create(credentials))
                .build()
            return SesMessageVendorClient(ses, userBaseUrl, serviceToken, from, objectMapper)
        }

        private fun clientBuilder(region: Region): SesV2ClientBuilder {
            return SesV2Client.builder().region(region).overrideConfiguration { config ->
                config.apiCallTimeout(TIMEOUT).retryStrategy(StandardRetryStrategy.builder().maxAttempts(1).build())
            }
        }
    }
}
