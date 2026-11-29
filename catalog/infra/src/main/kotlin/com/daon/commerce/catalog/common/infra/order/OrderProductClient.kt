package com.daon.commerce.catalog.common.infra.order

import com.daon.commerce.catalog.common.application.exception.ProductSourceUnavailableException
import com.daon.commerce.catalog.common.infra.order.dto.OrderProductScanResponse
import com.daon.commerce.catalog.common.infra.order.dto.OrderProductSearchResponse
import com.daon.commerce.catalog.common.infra.order.dto.OrderProductsResponse
import org.springframework.web.util.UriBuilder
import java.net.URI
import java.time.Duration

class OrderProductClient(
    baseUrl: String,
    serviceToken: String,
    connectTimeout: Duration,
    readTimeout: Duration,
) {
    private val http = OrderInternalHttp(
        baseUrl = baseUrl,
        serviceToken = serviceToken,
        connectTimeout = connectTimeout,
        readTimeout = readTimeout,
        unavailable = ::ProductSourceUnavailableException,
    )

    fun lookup(productIds: List<Long>): OrderProductsResponse {
        return http.get(OrderProductsResponse::class.java) { builder ->
            builder
                .path("/internal/products")
                .queryParam("ids", productIds.joinToString(","))
                .build()
        }
    }

    fun scan(afterId: Long, size: Int): OrderProductScanResponse {
        return http.get(OrderProductScanResponse::class.java) { builder ->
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
        return http.get(OrderProductSearchResponse::class.java) { builder ->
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
}
