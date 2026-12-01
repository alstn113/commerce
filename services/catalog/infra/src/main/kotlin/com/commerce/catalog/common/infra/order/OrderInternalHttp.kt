package com.commerce.catalog.common.infra.order

import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.util.UriBuilder
import java.net.URI
import java.net.http.HttpClient
import java.time.Duration

class OrderInternalHttp(
    baseUrl: String,
    serviceToken: String,
    connectTimeout: Duration,
    readTimeout: Duration,
    private val unavailable: (message: String, cause: Throwable?) -> RuntimeException,
) {
    private val restClient = RestClient
        .builder()
        .baseUrl(baseUrl)
        .defaultHeader(INTERNAL_SERVICE_TOKEN_HEADER, serviceToken)
        .requestFactory(
            JdkClientHttpRequestFactory(
                HttpClient
                    .newBuilder()
                    // 왜: 평문에서 HTTP/2는 폐기된 h2c 업그레이드뿐이라 1.1로 고정(architecture-edge.md 「HTTP 버전」)
                    .version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(connectTimeout)
                    .build(),
            ).apply { setReadTimeout(readTimeout) },
        ).build()

    fun <T : Any> get(type: Class<T>, uri: (UriBuilder) -> URI): T {
        try {
            return restClient
                .get()
                .uri { builder -> uri(builder) }
                .exchange { _, response ->
                    if (!response.statusCode.is2xxSuccessful) {
                        throw unavailable("order answered ${response.statusCode.value()}", null)
                    }
                    response.bodyTo(type) ?: throw unavailable("order answered an empty body", null)
                }
        } catch (exception: ResourceAccessException) {
            throw unavailable("order is unreachable", exception)
        } catch (exception: RestClientException) {
            throw unavailable("order answer is unreadable", exception)
        }
    }

    companion object {
        const val INTERNAL_SERVICE_TOKEN_HEADER = "X-Internal-Service-Token"
    }
}
