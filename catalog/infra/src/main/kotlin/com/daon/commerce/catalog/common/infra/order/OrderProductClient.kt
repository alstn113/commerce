package com.daon.commerce.catalog.common.infra.order

import com.daon.commerce.catalog.common.application.exception.ProductSourceUnavailableException
import com.daon.commerce.catalog.common.infra.order.dto.OrderProductScanResponse
import com.daon.commerce.catalog.common.infra.order.dto.OrderProductSearchResponse
import com.daon.commerce.catalog.common.infra.order.dto.OrderProductsResponse
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.util.UriBuilder
import java.net.URI
import java.time.Duration

class OrderProductClient(
    baseUrl: String,
    serviceToken: String,
    connectTimeout: Duration,
    readTimeout: Duration,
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

    fun lookup(productIds: List<Long>): OrderProductsResponse {
        return get(OrderProductsResponse::class.java) { builder ->
            builder
                .path("/internal/products")
                .queryParam("ids", productIds.joinToString(","))
                .build()
        }
    }

    fun scan(
        afterId: Long,
        size: Int,
    ): OrderProductScanResponse {
        return get(OrderProductScanResponse::class.java) { builder ->
            builder
                .path("/internal/products/scan")
                .queryParam("afterId", afterId)
                .queryParam("size", size)
                .build()
        }
    }

    fun search(
        keyword: String,
        category: String?,
        minPrice: Long?,
        maxPrice: Long?,
        before: Long?,
        size: Int,
    ): OrderProductSearchResponse {
        return get(OrderProductSearchResponse::class.java) { builder ->
            builder.path("/internal/products/search").queryParam("q", "{keyword}")
            if (category != null) {
                builder.queryParam("category", "{category}")
            }
            minPrice?.let { value -> builder.queryParam("minPrice", value) }
            maxPrice?.let { value -> builder.queryParam("maxPrice", value) }
            before?.let { value -> builder.queryParam("before", value) }
            builder.queryParam("size", size)
            builder.build(
                buildMap {
                    put("keyword", keyword)
                    category?.let { value -> put("category", value) }
                },
            )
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
                        throw ProductSourceUnavailableException("order answered ${response.statusCode.value()}")
                    }
                    response.bodyTo(type) ?: throw ProductSourceUnavailableException("order answered an empty body")
                }
        } catch (exception: ResourceAccessException) {
            throw ProductSourceUnavailableException("order is unreachable", exception)
        } catch (exception: RestClientException) {
            throw ProductSourceUnavailableException("order answer is unreadable", exception)
        }
    }

    companion object {
        const val INTERNAL_SERVICE_TOKEN_HEADER = "X-Internal-Service-Token"
    }
}
