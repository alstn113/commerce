package com.daon.commerce.catalog.common.infra.order

import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.util.UriBuilder
import java.net.URI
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
            SimpleClientHttpRequestFactory().apply {
                setConnectTimeout(connectTimeout)
                setReadTimeout(readTimeout)
            },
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
