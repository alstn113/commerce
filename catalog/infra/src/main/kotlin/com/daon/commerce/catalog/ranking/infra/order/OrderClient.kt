package com.daon.commerce.catalog.ranking.infra.order

import com.daon.commerce.catalog.ranking.application.exception.OrderUnavailableException
import com.daon.commerce.catalog.ranking.infra.order.config.OrderClientProperties
import com.daon.commerce.catalog.ranking.infra.order.dto.OrderProductSalesResponse
import com.daon.commerce.catalog.ranking.infra.order.dto.OrderProductsResponse
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.util.UriBuilder
import java.net.URI
import java.time.Instant
import java.util.Optional

@Component
class OrderClient(orderClientProperties: OrderClientProperties) {
    private val restClient = RestClient
        .builder()
        .baseUrl(orderClientProperties.baseUrl)
        .defaultHeader(INTERNAL_SERVICE_TOKEN_HEADER, orderClientProperties.serviceToken)
        .requestFactory(
            SimpleClientHttpRequestFactory().apply {
                setConnectTimeout(orderClientProperties.connectTimeout)
                setReadTimeout(orderClientProperties.readTimeout)
            },
        ).build()

    fun getProductSales(
        from: Instant,
        to: Instant,
        cursor: String?,
        pageOrders: Int,
    ): OrderProductSalesResponse {
        return get(OrderProductSalesResponse::class.java) { builder ->
            builder
                .path("/internal/product-sales")
                .queryParam("from", from.toString())
                .queryParam("to", to.toString())
                .queryParamIfPresent("cursor", Optional.ofNullable(cursor))
                .queryParam("pageOrders", pageOrders)
                .build()
        }
    }

    fun getProducts(productIds: List<Long>): OrderProductsResponse {
        return get(OrderProductsResponse::class.java) { builder ->
            builder
                .path("/internal/products")
                .queryParam("ids", productIds.joinToString(","))
                .build()
        }
    }

    private fun <T : Any> get(
        type: Class<T>,
        uri: (UriBuilder) -> URI,
    ): T {
        try {
            return restClient
                .get()
                .uri { builder -> uri(builder) }
                .exchange { _, response ->
                    if (!response.statusCode.is2xxSuccessful) {
                        throw OrderUnavailableException("order answered ${response.statusCode.value()}")
                    }
                    response.bodyTo(type) ?: throw OrderUnavailableException("order answered an empty body")
                }
        } catch (exception: ResourceAccessException) {
            throw OrderUnavailableException("order is unreachable", exception)
        } catch (exception: RestClientException) {
            throw OrderUnavailableException("order answer is unreadable", exception)
        }
    }

    companion object {
        const val INTERNAL_SERVICE_TOKEN_HEADER = "X-Internal-Service-Token"
    }
}
