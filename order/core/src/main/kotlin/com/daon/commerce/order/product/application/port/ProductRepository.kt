package com.daon.commerce.order.product.application.port

import com.daon.commerce.order.product.domain.Product
import com.daon.commerce.order.product.domain.ProductSearchCondition
import java.time.Instant

interface ProductRepository {
    fun create(
        name: String,
        category: String,
        price: Long,
        stock: Int,
        now: Instant,
    ): Product

    fun lock(productId: Long): Product?

    fun update(
        product: Product,
        now: Instant,
    ): Product

    fun find(productId: Long): Product?

    fun findAll(productIds: Collection<Long>): List<Product>

    fun findOnSale(
        category: String?,
        before: Long?,
        limit: Int,
    ): List<Product>

    fun scan(
        afterId: Long,
        limit: Int,
    ): List<Product>

    fun searchOnSale(condition: ProductSearchCondition): List<Product>

    fun decreaseStock(
        productId: Long,
        quantity: Int,
    ): Boolean

    fun increaseStock(
        productId: Long,
        quantity: Int,
    )

    fun lockAll(productIds: Collection<Long>)

    fun stockOf(productIds: Collection<Long>): Map<Long, Int>

    fun priceOf(productIds: Collection<Long>): Map<Long, Long>
}
