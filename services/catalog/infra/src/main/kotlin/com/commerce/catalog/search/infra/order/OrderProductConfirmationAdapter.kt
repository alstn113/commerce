package com.commerce.catalog.search.infra.order

import com.commerce.catalog.common.domain.ProductStatus
import com.commerce.catalog.common.infra.order.GuardedOrderCall
import com.commerce.catalog.common.infra.order.OrderProductClient
import com.commerce.catalog.common.infra.order.config.OrderProductProperties
import com.commerce.catalog.search.application.ProductConfirmer
import com.commerce.catalog.search.domain.ProductSnapshot
import io.github.resilience4j.bulkhead.BulkheadRegistry
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.springframework.stereotype.Component

@Component
class OrderProductConfirmationAdapter(
    circuitBreakerRegistry: CircuitBreakerRegistry,
    bulkheadRegistry: BulkheadRegistry,
    orderProductProperties: OrderProductProperties,
) : ProductConfirmer {
    private val orderProductClient = OrderProductClient(
        baseUrl = orderProductProperties.baseUrl,
        serviceToken = orderProductProperties.serviceToken,
        connectTimeout = orderProductProperties.connectTimeout,
        readTimeout = orderProductProperties.lookupTimeout,
    )
    private val guardedOrderCall = GuardedOrderCall(
        circuitBreakerRegistry = circuitBreakerRegistry,
        bulkheadRegistry = bulkheadRegistry,
        circuitName = CIRCUIT_BREAKER,
        maxConcurrent = orderProductProperties.maxConcurrentLookups,
    )

    override fun confirm(productIds: List<Long>): List<ProductSnapshot> {
        return productIds
            .chunked(CONFIRM_CHUNK_SIZE)
            .flatMap { chunk -> guardedOrderCall.execute { orderProductClient.lookup(chunk) }.items }
            .mapNotNull { product ->
                val status = ProductStatus.entries.firstOrNull { candidate -> candidate.name == product.status }
                    ?: return@mapNotNull null
                ProductSnapshot(
                    productId = product.productId,
                    name = product.name,
                    category = product.category,
                    price = product.price,
                    stock = product.stock,
                    status = status,
                )
            }
    }

    companion object {
        const val CIRCUIT_BREAKER = "order-confirm"
        const val CONFIRM_CHUNK_SIZE = 100
    }
}
