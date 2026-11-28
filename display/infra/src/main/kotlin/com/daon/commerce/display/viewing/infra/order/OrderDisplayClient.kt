package com.daon.commerce.display.viewing.infra.order

import com.daon.commerce.display.viewing.infra.order.config.OrderDisplayProperties
import com.daon.commerce.display.viewing.infra.order.dto.OrderDisplayProductsResponse
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import java.net.SocketTimeoutException

@Component
class OrderDisplayClient(orderDisplayProperties: OrderDisplayProperties) {
    private val restClient = RestClient
        .builder()
        .baseUrl(orderDisplayProperties.baseUrl)
        .defaultHeader(INTERNAL_SERVICE_TOKEN_HEADER, orderDisplayProperties.serviceToken)
        .requestFactory(
            SimpleClientHttpRequestFactory().apply {
                setConnectTimeout(orderDisplayProperties.connectTimeout)
                setReadTimeout(orderDisplayProperties.readTimeout)
            },
        ).build()

    fun getProducts(productIds: List<Long>): OrderDisplayProductsResponse {
        try {
            return checkNotNull(
                restClient
                    .get()
                    .uri { builder ->
                        builder
                            .path("/internal/display/products")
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
        return if (exception.cause is SocketTimeoutException) {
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
