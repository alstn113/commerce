package com.commerce.catalog.search.infra.order

import com.commerce.catalog.common.domain.ProductStatus
import com.commerce.catalog.common.infra.order.GuardedOrderCall
import com.commerce.catalog.common.infra.order.OrderProductClient
import com.commerce.catalog.common.infra.order.config.OrderProductProperties
import com.commerce.catalog.search.application.ProductFallbackSearcher
import com.commerce.catalog.search.application.dto.FallbackSearchQuery
import com.commerce.catalog.search.domain.FallbackPage
import com.commerce.catalog.search.domain.ProductSnapshot
import io.github.resilience4j.bulkhead.BulkheadRegistry
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.springframework.stereotype.Component

@Component
class OrderFallbackSearchAdapter(
    circuitBreakerRegistry: CircuitBreakerRegistry,
    bulkheadRegistry: BulkheadRegistry,
    orderProductProperties: OrderProductProperties,
) : ProductFallbackSearcher {
    private val orderProductClient = OrderProductClient(
        baseUrl = orderProductProperties.baseUrl,
        serviceToken = orderProductProperties.serviceToken,
        connectTimeout = orderProductProperties.connectTimeout,
        readTimeout = orderProductProperties.fallbackTimeout,
    )
    private val guardedOrderCall = GuardedOrderCall(
        circuitBreakerRegistry = circuitBreakerRegistry,
        bulkheadRegistry = bulkheadRegistry,
        circuitName = CIRCUIT_BREAKER,
        maxConcurrent = orderProductProperties.maxConcurrentFallbacks,
    )

    override fun search(query: FallbackSearchQuery): FallbackPage {
        val response = guardedOrderCall.execute {
            orderProductClient.search(
                keyword = query.keyword,
                category = query.category,
                minPrice = query.minPrice,
                maxPrice = query.maxPrice,
                before = query.before,
                size = query.size,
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
