package com.commerce.order.product.application

import com.commerce.order.product.domain.Product
import com.commerce.order.product.domain.ProductSearchCondition
import com.commerce.order.product.domain.ProductStatus
import java.time.Instant

interface ProductRepository {
    fun create(
        name: String,
        category: String,
        optionNames: List<String>,
        price: Long,
        now: Instant,
    ): Product

    fun lock(productId: Long): Product?

    fun update(product: Product, now: Instant): Product

    fun find(productId: Long): Product?

    fun findAll(productIds: Collection<Long>): List<Product>

    fun findOnSale(category: String?, before: Long?, limit: Int): List<Product>

    fun findForAdministration(status: ProductStatus?, before: Long?, limit: Int): List<Product>

    fun scan(afterId: Long, limit: Int): List<Product>

    fun searchOnSale(condition: ProductSearchCondition): List<Product>
}
