package com.daon.commerce.catalog.ranking.infra.order

import com.daon.commerce.catalog.common.domain.ProductStatus
import com.daon.commerce.catalog.ranking.application.exception.OrderUnavailableException
import com.daon.commerce.catalog.ranking.application.port.ProductSalesPort
import com.daon.commerce.catalog.ranking.application.port.ProductStatusPort
import com.daon.commerce.catalog.ranking.domain.ProductSalesPage
import com.daon.commerce.catalog.ranking.domain.ProductStatusSnapshot
import com.daon.commerce.catalog.ranking.domain.SoldItem
import com.daon.commerce.catalog.ranking.infra.order.config.OrderClientProperties
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.concurrent.Semaphore

@Component
class OrderAdapter(
    private val orderClient: OrderClient,
    circuitBreakerRegistry: CircuitBreakerRegistry,
    orderClientProperties: OrderClientProperties,
) : ProductSalesPort,
    ProductStatusPort {
    private val circuitBreaker = circuitBreakerRegistry.circuitBreaker(CIRCUIT_BREAKER)
    private val lookupSlots = Semaphore(orderClientProperties.maxConcurrentLookups)
    private val salesPageSlots = Semaphore(orderClientProperties.maxConcurrentSalesPages)

    override fun fetchPage(
        from: Instant,
        to: Instant,
        cursor: String?,
        pageOrders: Int,
    ): ProductSalesPage {
        val response = guarded(salesPageSlots) {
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
            .flatMap { chunk -> guarded(lookupSlots) { orderClient.getProducts(chunk) }.items }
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

    private fun <T> guarded(
        slots: Semaphore,
        call: () -> T,
    ): T {
        if (!slots.tryAcquire()) {
            throw OrderUnavailableException("too many concurrent order calls")
        }
        try {
            return circuitBreaker.executeSupplier { call() }
        } catch (exception: CallNotPermittedException) {
            throw OrderUnavailableException("order circuit is open", exception)
        } finally {
            slots.release()
        }
    }

    companion object {
        const val CIRCUIT_BREAKER = "order-ranking"
        const val LOOKUP_CHUNK_SIZE = 100
    }
}
