package com.daon.commerce.catalog.common.infra.order

import com.daon.commerce.catalog.common.application.exception.ProductSourceUnavailableException
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import java.util.concurrent.Semaphore

class GuardedOrderCall(
    circuitBreakerRegistry: CircuitBreakerRegistry,
    circuitName: String,
    maxConcurrent: Int,
) {
    private val circuitBreaker = circuitBreakerRegistry.circuitBreaker(circuitName)
    private val slots = Semaphore(maxConcurrent)

    fun <T> execute(call: () -> T): T {
        if (!slots.tryAcquire()) {
            throw ProductSourceUnavailableException("too many concurrent order calls")
        }
        try {
            return circuitBreaker.executeSupplier { call() }
        } catch (exception: CallNotPermittedException) {
            throw ProductSourceUnavailableException("order circuit is open", exception)
        } finally {
            slots.release()
        }
    }
}
