package com.daon.commerce.system.support

import com.daon.commerce.order.product.application.port.ProductEventPublishPort
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicInteger

class FaultyProductEventPublisher(private val productEventPublishPort: ProductEventPublishPort) :
    ProductEventPublishPort {
    val failNext = AtomicInteger()
    val neverAcknowledgeNext = AtomicInteger()
    val publishCalls = AtomicInteger()

    @Volatile var beforePublish: (Int) -> Unit = {}

    fun reset() {
        failNext.set(0)
        neverAcknowledgeNext.set(0)
        publishCalls.set(0)
        beforePublish = {}
    }

    override fun publish(key: String, value: String): CompletableFuture<*> {
        beforePublish(publishCalls.incrementAndGet())
        if (failNext.getAndUpdate { remaining -> maxOf(0, remaining - 1) } > 0) {
            return CompletableFuture.failedFuture<Unit>(IllegalStateException("broker unavailable"))
        }
        if (neverAcknowledgeNext.getAndUpdate { remaining -> maxOf(0, remaining - 1) } > 0) {
            return CompletableFuture<Unit>()
        }
        return productEventPublishPort.publish(key, value)
    }
}
