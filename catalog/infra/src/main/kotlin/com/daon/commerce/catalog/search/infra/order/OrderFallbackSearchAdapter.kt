package com.daon.commerce.catalog.search.infra.order

import com.daon.commerce.catalog.common.domain.ProductStatus
import com.daon.commerce.catalog.common.infra.order.GuardedOrderCall
import com.daon.commerce.catalog.common.infra.order.OrderProductClient
import com.daon.commerce.catalog.common.infra.order.config.OrderProductProperties
import com.daon.commerce.catalog.search.application.port.ProductFallbackSearchPort
import com.daon.commerce.catalog.search.domain.FallbackPage
import com.daon.commerce.catalog.search.domain.ProductSnapshot
import com.daon.commerce.catalog.search.domain.SearchCriteria
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.springframework.stereotype.Component

@Component
class OrderFallbackSearchAdapter(
    circuitBreakerRegistry: CircuitBreakerRegistry,
    orderProductProperties: OrderProductProperties,
) : ProductFallbackSearchPort {
    private val orderProductClient = OrderProductClient(
        baseUrl = orderProductProperties.baseUrl,
        serviceToken = orderProductProperties.serviceToken,
        connectTimeout = orderProductProperties.connectTimeout,
        readTimeout = orderProductProperties.fallbackTimeout,
    )
    private val guardedOrderCall = GuardedOrderCall(
        circuitBreakerRegistry = circuitBreakerRegistry,
        circuitName = CIRCUIT_BREAKER,
        maxConcurrent = orderProductProperties.maxConcurrentFallbacks,
    )

    override fun search(
        criteria: SearchCriteria,
        before: Long?,
        size: Int,
    ): FallbackPage {
        val response = guardedOrderCall.execute {
            orderProductClient.search(
                keyword = checkNotNull(criteria.keyword) { "fallback search needs a keyword" },
                category = criteria.category,
                minPrice = criteria.minPrice,
                maxPrice = criteria.maxPrice,
                before = before,
                size = size,
            )
        }
        return FallbackPage(
            items = response.items.map { product ->
                ProductSnapshot(
                    productId = product.productId,
                    name = product.name,
                    category = product.category,
                    price = product.price,
                    stock = product.stock,
                    status = ProductStatus.ON_SALE,
                )
            },
            nextBefore = response.nextBefore,
        )
    }

    companion object {
        const val CIRCUIT_BREAKER = "order-fallback"
    }
}
