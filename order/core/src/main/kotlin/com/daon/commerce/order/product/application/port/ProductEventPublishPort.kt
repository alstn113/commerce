package com.daon.commerce.order.product.application.port

import java.util.concurrent.CompletableFuture

interface ProductEventPublishPort {
    fun publish(
        key: String,
        value: String,
    ): CompletableFuture<*>
}
