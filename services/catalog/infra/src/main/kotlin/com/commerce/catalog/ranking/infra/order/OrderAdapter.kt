package com.commerce.catalog.ranking.infra.order

import com.commerce.catalog.common.domain.ProductStatus
import com.commerce.catalog.ranking.application.ProductSalesReader
import com.commerce.catalog.ranking.application.ProductStatusReader
import com.commerce.catalog.ranking.application.exception.OrderUnavailableException
import com.commerce.catalog.ranking.domain.ProductSalesPage
import com.commerce.catalog.ranking.domain.ProductStatusSnapshot
import com.commerce.catalog.ranking.domain.SoldItem
import com.commerce.catalog.ranking.infra.order.config.OrderClientProperties
import io.github.resilience4j.bulkhead.Bulkhead
import io.github.resilience4j.bulkhead.BulkheadConfig
import io.github.resilience4j.bulkhead.BulkheadFullException
import io.github.resilience4j.bulkhead.BulkheadRegistry
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant

@Component
class OrderAdapter(
    private val orderClient: OrderClient,
    circuitBreakerRegistry: CircuitBreakerRegistry,
    private val bulkheadRegistry: BulkheadRegistry,
    orderClientProperties: OrderClientProperties,
) : ProductSalesReader,
    ProductStatusReader {
    private val circuitBreaker = circuitBreakerRegistry.circuitBreaker(CIRCUIT_BREAKER)
    private val lookupBulkhead = bulkheadOf("order-ranking-lookup", orderClientProperties.maxConcurrentLookups)
    private val salesPageBulkhead = bulkheadOf(
        "order-ranking-sales-page",
        orderClientProperties.maxConcurrentSalesPages,
    )

    override fun fetchPage(
        from: Instant,
        to: Instant,
        cursor: String?,
        pageOrders: Int,
    ): ProductSalesPage {
        val response = guarded(salesPageBulkhead) {
            orderClient.getProductSales(
                from = from,
                to = to,
                cursor = cursor,
                pageOrders = pageOrders,
            )
        }
        return ProductSalesPage(
            items = response.items.map { item -> SoldItem(productId = item.productId, quantity = item.quantity) },
            nextCursor = response.nextCursor,
        )
    }

    override fun lookup(productIds: List<Long>): List<ProductStatusSnapshot> {
        return productIds
            .chunked(LOOKUP_CHUNK_SIZE)
            .flatMap { chunk -> guarded(lookupBulkhead) { orderClient.getProducts(chunk) }.items }
            .mapNotNull { product ->
                val status = ProductStatus.entries.firstOrNull { candidate -> candidate.name == product.status }
                    ?: return@mapNotNull null
                ProductStatusSnapshot(
                    productId = product.productId,
                    status = status,
                    name = product.name,
                    price = product.price,
                )
            }
    }

    private fun bulkheadOf(name: String, maxConcurrentCalls: Int): Bulkhead {
        val config = BulkheadConfig
            .custom()
            .maxConcurrentCalls(maxConcurrentCalls)
            .maxWaitDuration(Duration.ZERO)
            .writableStackTraceEnabled(false)
            .build()
        return bulkheadRegistry.bulkhead(name, config)
    }

    private fun <T> guarded(bulkhead: Bulkhead, call: () -> T): T {
        try {
            return bulkhead.executeSupplier { circuitBreaker.executeSupplier { call() } }
        } catch (exception: BulkheadFullException) {
            throw OrderUnavailableException("too many concurrent order calls")
        } catch (exception: CallNotPermittedException) {
            throw OrderUnavailableException("order circuit is open", exception)
        }
    }

    companion object {
        const val CIRCUIT_BREAKER = "order-ranking"
        const val LOOKUP_CHUNK_SIZE = 100
    }
}
