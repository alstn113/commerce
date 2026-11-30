package com.commerce.order.outbox.infra.coupon

import com.commerce.order.outbox.infra.coupon.dto.CouponUsageResponse
import org.slf4j.LoggerFactory
import org.springframework.http.ResponseEntity
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import java.net.http.HttpClient
import java.time.Duration

class RestCouponClient(baseUrl: String, internalServiceToken: String) : CouponClient {
    private val log = LoggerFactory.getLogger(javaClass)
    private val restClient = RestClient
        .builder()
        .baseUrl(baseUrl)
        .defaultHeader(INTERNAL_SERVICE_TOKEN_HEADER, internalServiceToken)
        .requestFactory(
            JdkClientHttpRequestFactory(
                HttpClient
                    .newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(CONNECT_TIMEOUT)
                    .build(),
            ).apply { setReadTimeout(READ_TIMEOUT) },
        ).build()

    override fun post(path: String, body: Any): ResponseEntity<CouponUsageResponse> {
        try {
            val response = restClient
                .post()
                .uri(path)
                .body(body)
                .exchange { _, clientResponse ->
                    ResponseEntity
                        .status(clientResponse.statusCode)
                        .body(readBody(path, clientResponse))
                }
            return checkNotNull(response)
        } catch (exception: ResourceAccessException) {
            throw CouponUnavailableException(exception)
        }
    }

    private fun readBody(
        path: String,
        clientResponse: RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse,
    ): CouponUsageResponse {
        try {
            return clientResponse.bodyTo(CouponUsageResponse::class.java) ?: CouponUsageResponse()
        } catch (exception: RestClientException) {
            log.warn(
                "coupon {} {} body unreadable: {}",
                path,
                clientResponse.statusCode,
                exception.javaClass.simpleName,
            )
            return CouponUsageResponse()
        }
    }

    companion object {
        const val INTERNAL_SERVICE_TOKEN_HEADER = "X-Internal-Service-Token"
        val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(1)
        val READ_TIMEOUT: Duration = Duration.ofSeconds(3)
    }
}
