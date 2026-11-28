package com.daon.commerce.display.viewing.infra.order

import com.daon.commerce.display.viewing.application.ViewingStatistics
import com.daon.commerce.display.viewing.application.exception.ProductSourceUnavailableException
import com.daon.commerce.display.viewing.application.port.ProductCardPort
import com.daon.commerce.display.viewing.domain.ProductCard
import com.daon.commerce.display.viewing.domain.ViewingMetric
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.springframework.stereotype.Component

@Component
class OrderDisplayProductAdapter(
    private val orderDisplayClient: OrderDisplayClient,
    circuitBreakerRegistry: CircuitBreakerRegistry,
    private val viewingStatistics: ViewingStatistics,
) : ProductCardPort {
    private val circuitBreaker = circuitBreakerRegistry.circuitBreaker(CIRCUIT_BREAKER)

    override fun lookup(productIds: List<Long>): List<ProductCard> {
        try {
            val response = circuitBreaker.executeSupplier { orderDisplayClient.getProducts(productIds) }
            viewingStatistics.count(ViewingMetric.ORDER_LOOKUPS, RESULT_OK)
            return response.items.map { item -> item.toCard() }
        } catch (exception: CallNotPermittedException) {
            viewingStatistics.count(ViewingMetric.ORDER_LOOKUPS, RESULT_CIRCUIT_OPEN)
            throw ProductSourceUnavailableException("order circuit is open", exception)
        } catch (exception: OrderDisplayCallException) {
            viewingStatistics.count(ViewingMetric.ORDER_LOOKUPS, exception.kind.name.lowercase())
            throw ProductSourceUnavailableException("order lookup failed: ${exception.kind}", exception)
        }
    }

    companion object {
        const val CIRCUIT_BREAKER = "order-display"
        private const val RESULT_OK = "ok"
        private const val RESULT_CIRCUIT_OPEN = "circuit_open"
    }
}
