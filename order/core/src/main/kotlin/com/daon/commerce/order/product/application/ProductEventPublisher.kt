package com.daon.commerce.order.product.application

import java.util.concurrent.CompletableFuture

interface ProductEventPublisher {
    fun publish(key: String, value: String): CompletableFuture<*>
}
