package com.commerce.catalog.common.infra.order

import com.commerce.catalog.common.application.exception.ProductSourceUnavailableException
import com.commerce.catalog.common.infra.order.dto.OrderProductScanResponse
import com.commerce.catalog.common.infra.order.dto.OrderProductSearchResponse
import com.commerce.catalog.common.infra.order.dto.OrderProductsResponse
import com.commerce.catalog.search.application.dto.FallbackSearchQuery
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
                .path("/internal/v1/products")
                .queryParam("ids", productIds.joinToString(","))
                .build()
        }
    }

    fun scan(afterId: Long, size: Int): OrderProductScanResponse {
        return http.get(OrderProductScanResponse::class.java) { builder ->
            builder
                .path("/internal/v1/products/scan")
                .queryParam("afterId", afterId)
                .queryParam("size", size)
                .build()
        }
    }

    fun search(query: FallbackSearchQuery): OrderProductSearchResponse {
        return http.get(OrderProductSearchResponse::class.java) { builder ->
            builder.path("/internal/v1/products/search").queryParam("q", "{keyword}")
            if (query.category != null) {
                builder.queryParam("category", "{category}")
            }
            query.minPrice?.let { value -> builder.queryParam("minPrice", value) }
            query.maxPrice?.let { value -> builder.queryParam("maxPrice", value) }
            query.before?.let { value -> builder.queryParam("before", value) }
            builder.queryParam("size", query.size)
            builder.build(
                buildMap {
                    put("keyword", query.keyword)
                    query.category?.let { value -> put("category", value) }
                },
            )
        }
    }
}
