package com.commerce.catalog.indexing.infra.order

import com.commerce.catalog.common.infra.order.GuardedOrderCall
import com.commerce.catalog.common.infra.order.OrderProductClient
import com.commerce.catalog.common.infra.order.config.OrderProductProperties
import com.commerce.catalog.indexing.application.ProductScanner
import com.commerce.catalog.indexing.domain.ProductDocument
import com.commerce.catalog.indexing.domain.ProductScanPage
import io.github.resilience4j.bulkhead.BulkheadRegistry
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.springframework.stereotype.Component
import java.time.Clock

@Component
class OrderProductScanAdapter(
    circuitBreakerRegistry: CircuitBreakerRegistry,
    bulkheadRegistry: BulkheadRegistry,
    orderProductProperties: OrderProductProperties,
    private val clock: Clock,
) : ProductScanner {
    private val orderProductClient = OrderProductClient(
        baseUrl = orderProductProperties.baseUrl,
        serviceToken = orderProductProperties.serviceToken,
        connectTimeout = orderProductProperties.connectTimeout,
        readTimeout = orderProductProperties.scanTimeout,
    )
    private val guardedOrderCall = GuardedOrderCall(
        circuitBreakerRegistry = circuitBreakerRegistry,
        bulkheadRegistry = bulkheadRegistry,
        circuitName = CIRCUIT_BREAKER,
        maxConcurrent = 1,
    )

    override fun scan(afterId: Long, size: Int): ProductScanPage {
        val response = guardedOrderCall.execute { orderProductClient.scan(afterId = afterId, size = size) }
        val readAt = clock.instant()
        return ProductScanPage(
            documents = response.items.map { item ->
                ProductDocument(
                    productId = item.productId,
                    version = item.version,
                    name = item.name,
                    category = item.category,
                    price = item.price,
                    status = item.status,
                    occurredAt = readAt,
                )
            },
            nextAfterId = response.nextAfterId,
        )
    }

    companion object {
        const val CIRCUIT_BREAKER = "order-scan"
    }
}
