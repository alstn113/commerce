package com.commerce.catalog.ranking.infra.order

import com.commerce.catalog.common.infra.order.OrderInternalHttp
import com.commerce.catalog.ranking.application.exception.OrderUnavailableException
import com.commerce.catalog.ranking.infra.order.config.OrderClientProperties
import com.commerce.catalog.ranking.infra.order.dto.OrderProductSalesResponse
import com.commerce.catalog.ranking.infra.order.dto.OrderProductsResponse
import org.springframework.stereotype.Component
import org.springframework.web.util.UriBuilder
import java.net.URI
import java.time.Instant
import java.util.Optional

@Component
class OrderClient(orderClientProperties: OrderClientProperties) {
    private val http = OrderInternalHttp(
        baseUrl = orderClientProperties.baseUrl,
        serviceToken = orderClientProperties.serviceToken,
        connectTimeout = orderClientProperties.connectTimeout,
        readTimeout = orderClientProperties.readTimeout,
        unavailable = ::OrderUnavailableException,
    )

    fun getProductSales(
        from: Instant,
        to: Instant,
        cursor: String?,
        pageOrders: Int,
    ): OrderProductSalesResponse {
        return http.get(OrderProductSalesResponse::class.java) { builder ->
            builder
                .path("/internal/v1/product-sales")
                .queryParam("from", from.toString())
                .queryParam("to", to.toString())
                .queryParamIfPresent("cursor", Optional.ofNullable(cursor))
                .queryParam("pageOrders", pageOrders)
                .build()
        }
    }

    fun getProducts(productIds: List<Long>): OrderProductsResponse {
        return http.get(OrderProductsResponse::class.java) { builder ->
            builder
                .path("/internal/v1/products")
                .queryParam("ids", productIds.joinToString(","))
                .build()
        }
    }
}
