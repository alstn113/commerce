package com.commerce.display.viewing.infra.order

import com.commerce.display.viewing.infra.order.config.OrderDisplayProperties
import com.commerce.display.viewing.infra.order.dto.OrderDisplayProductsResponse
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import java.net.SocketTimeoutException
import java.net.http.HttpClient
import java.net.http.HttpTimeoutException

@Component
class OrderDisplayClient(orderDisplayProperties: OrderDisplayProperties) {
    private val restClient = RestClient
        .builder()
        .baseUrl(orderDisplayProperties.baseUrl)
        .defaultHeader(INTERNAL_SERVICE_TOKEN_HEADER, orderDisplayProperties.serviceToken)
        .requestFactory(
            JdkClientHttpRequestFactory(
                HttpClient
                    .newBuilder()
                    // 왜: 평문에서 HTTP/2는 폐기된 h2c 업그레이드뿐이라 1.1로 고정(architecture-edge.md 「HTTP 버전」)
                    .version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(orderDisplayProperties.connectTimeout)
                    .build(),
            ).apply { setReadTimeout(orderDisplayProperties.readTimeout) },
        ).build()

    fun getProducts(productIds: List<Long>): OrderDisplayProductsResponse {
        try {
            return checkNotNull(
                restClient
                    .get()
                    .uri { builder ->
                        builder
                            .path("/internal/v1/display/products")
                            .queryParam("ids", productIds.joinToString(","))
                            .build()
                    }.exchange { _, response -> readBody(response) },
            )
        } catch (exception: ResourceAccessException) {
            throw OrderDisplayCallException(kindOf(exception), "order is unreachable", exception)
        } catch (exception: RestClientException) {
            throw OrderDisplayCallException(OrderLookupKind.ERROR, "order answer is unreadable", exception)
        }
    }

    private fun readBody(
        response: RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse,
    ): OrderDisplayProductsResponse {
        if (!response.statusCode.is2xxSuccessful) {
            throw OrderDisplayCallException(
                kindOf(response),
                "order answered ${response.statusCode.value()}",
            )
        }
        return response.bodyTo(OrderDisplayProductsResponse::class.java)
            ?: throw OrderDisplayCallException(OrderLookupKind.ERROR, "order answered an empty body")
    }

    private fun kindOf(response: RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse): OrderLookupKind {
        val body = String(response.body.readAllBytes(), Charsets.UTF_8)
        return when {
            body.contains(BUSY_CODE) -> OrderLookupKind.BUSY
            body.contains(TIMEOUT_CODE) -> OrderLookupKind.TIMEOUT
            else -> OrderLookupKind.ERROR
        }
    }

    private fun kindOf(exception: ResourceAccessException): OrderLookupKind {
        return if (exception.cause is SocketTimeoutException || exception.cause is HttpTimeoutException) {
            OrderLookupKind.TIMEOUT
        } else {
            OrderLookupKind.ERROR
        }
    }

    companion object {
        const val INTERNAL_SERVICE_TOKEN_HEADER = "X-Internal-Service-Token"
        private const val BUSY_CODE = "PRODUCT_READ_BUSY"
        private const val TIMEOUT_CODE = "PRODUCT_READ_TIMEOUT"
    }
}
