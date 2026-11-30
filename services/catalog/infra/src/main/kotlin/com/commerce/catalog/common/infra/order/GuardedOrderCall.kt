package com.commerce.catalog.common.infra.order

import com.commerce.catalog.common.application.exception.ProductSourceUnavailableException
import io.github.resilience4j.bulkhead.BulkheadConfig
import io.github.resilience4j.bulkhead.BulkheadFullException
import io.github.resilience4j.bulkhead.BulkheadRegistry
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import java.time.Duration

class GuardedOrderCall(
    circuitBreakerRegistry: CircuitBreakerRegistry,
    bulkheadRegistry: BulkheadRegistry,
    circuitName: String,
    maxConcurrent: Int,
) {
    private val circuitBreaker = circuitBreakerRegistry.circuitBreaker(circuitName)
    private val bulkhead = bulkheadRegistry.bulkhead(
        circuitName,
        BulkheadConfig
            .custom()
            .maxConcurrentCalls(maxConcurrent)
            .maxWaitDuration(Duration.ZERO)
            .writableStackTraceEnabled(false)
            .build(),
    )

    fun <T> execute(call: () -> T): T {
        try {
            return bulkhead.executeSupplier { circuitBreaker.executeSupplier { call() } }
        } catch (exception: BulkheadFullException) {
            throw ProductSourceUnavailableException("too many concurrent order calls")
        } catch (exception: CallNotPermittedException) {
            throw ProductSourceUnavailableException("order circuit is open", exception)
        }
    }
}
