package com.commerce.order

import com.commerce.order.product.application.ProductEventPublisher
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicInteger

class FaultyProductEventPublisher(private val productEventPublisher: ProductEventPublisher) :
    ProductEventPublisher {
    val failNext = AtomicInteger()

    fun reset() {
        failNext.set(0)
    }

    override fun publish(key: String, value: String): CompletableFuture<*> {
        if (failNext.getAndUpdate { remaining -> maxOf(0, remaining - 1) } > 0) {
            return CompletableFuture.failedFuture<Unit>(IllegalStateException("broker unavailable"))
        }
        return productEventPublisher.publish(key, value)
    }
}
