package com.daon.commerce.order.product.application.port

import com.daon.commerce.order.product.domain.Sku
import java.time.Duration
import java.time.Instant

interface SkuRepository {
    fun create(sku: Sku, now: Instant): Sku

    fun hasOption(productId: Long, firstOptionValue: String, secondOptionValue: String): Boolean

    fun findByProduct(productId: Long): List<Sku>

    fun findAll(skuIds: Collection<Long>): List<Sku>

    fun lockByProduct(productId: Long): List<Sku>

    fun lockAll(skuIds: Collection<Long>): List<Sku>

    fun update(sku: Sku, now: Instant)

    fun decreaseStock(skuId: Long, quantity: Int): Boolean

    fun increaseStock(skuId: Long, quantity: Int)

    fun availableStockOf(productIds: Collection<Long>, queryTimeout: Duration): Map<Long, Int>
}
