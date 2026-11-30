package com.commerce.catalog.search.infra.order

import com.commerce.catalog.common.domain.ProductStatus
import com.commerce.catalog.common.infra.order.GuardedOrderCall
import com.commerce.catalog.common.infra.order.OrderProductClient
import com.commerce.catalog.common.infra.order.config.OrderProductProperties
import com.commerce.catalog.search.application.ProductFallbackSearcher
import com.commerce.catalog.search.domain.FallbackPage
import com.commerce.catalog.search.domain.ProductSnapshot
import com.commerce.catalog.search.domain.SearchCriteria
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

    override fun search(criteria: SearchCriteria, before: Long?, size: Int): FallbackPage {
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
