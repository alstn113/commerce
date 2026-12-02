package com.commerce.order.outbox.infra.coupon

import com.commerce.order.outbox.infra.coupon.dto.CouponDiscountsResponse
import com.commerce.order.outbox.infra.coupon.dto.CouponUsageResponse
import com.commerce.order.outbox.infra.coupon.dto.ReserveCouponRequest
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
    private val restClient = restClientOf(baseUrl, internalServiceToken, READ_TIMEOUT)
    private val discountsRestClient = restClientOf(baseUrl, internalServiceToken, DISCOUNTS_READ_TIMEOUT)

    override fun reserve(userCouponId: Long, request: ReserveCouponRequest): ResponseEntity<CouponUsageResponse> {
        try {
            val response = restClient
                .post()
                .uri("/internal/v1/coupons/{userCouponId}/reserve", userCouponId)
                .body(request)
                .exchange { clientRequest, clientResponse ->
                    ResponseEntity
                        .status(clientResponse.statusCode)
                        .body(readBody(clientRequest.uri.rawPath, clientResponse))
                }
            return checkNotNull(response)
        } catch (exception: ResourceAccessException) {
            throw CouponUnavailableException(exception)
        }
    }

    override fun getDiscounts(userId: Long, orderAmount: Long): ResponseEntity<CouponDiscountsResponse> {
        try {
            val response = discountsRestClient
                .get()
                .uri { builder ->
                    builder
                        .path("/internal/v1/coupons/discounts")
                        .queryParam("userId", userId)
                        .queryParam("orderAmount", orderAmount)
                        .build()
                }.exchange { clientRequest, clientResponse ->
                    ResponseEntity
                        .status(clientResponse.statusCode)
                        .body(readDiscounts(clientRequest.uri.rawPath, clientResponse))
                }
            return checkNotNull(response)
        } catch (exception: ResourceAccessException) {
            throw CouponUnavailableException(exception)
        }
    }

    private fun readDiscounts(
        path: String,
        clientResponse: RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse,
    ): CouponDiscountsResponse {
        try {
            return clientResponse.bodyTo(CouponDiscountsResponse::class.java) ?: CouponDiscountsResponse()
        } catch (exception: RestClientException) {
            log.warn(
                "coupon {} {} body unreadable: {}",
                path,
                clientResponse.statusCode,
                exception.javaClass.simpleName,
            )
            return CouponDiscountsResponse()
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
        val DISCOUNTS_READ_TIMEOUT: Duration = Duration.ofSeconds(1)

        private fun restClientOf(baseUrl: String, internalServiceToken: String, readTimeout: Duration): RestClient {
            return RestClient
                .builder()
                .baseUrl(baseUrl)
                .defaultHeader(INTERNAL_SERVICE_TOKEN_HEADER, internalServiceToken)
                .requestFactory(
                    JdkClientHttpRequestFactory(
                        HttpClient
                            .newBuilder()
                            // 왜: 평문에서 HTTP/2는 폐기된 h2c 업그레이드뿐이라 1.1로 고정(architecture-edge.md 「HTTP 버전」)
                            .version(HttpClient.Version.HTTP_1_1)
                            .connectTimeout(CONNECT_TIMEOUT)
                            .build(),
                    ).apply { setReadTimeout(readTimeout) },
                ).build()
        }
    }
}
