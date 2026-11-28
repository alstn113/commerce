package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.exception.ProductNotFoundException
import com.daon.commerce.order.product.application.exception.ProductVersionConflictException
import com.daon.commerce.order.product.application.port.ProductEventRepository
import com.daon.commerce.order.product.application.port.ProductRepository
import com.daon.commerce.order.product.application.port.SkuRepository
import com.daon.commerce.order.product.domain.ProductSnapshot
import com.daon.commerce.order.product.domain.Sku
import com.daon.commerce.order.product.domain.event.ProductEvent
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant

@Component
class ProductChangeHandler(
    private val productRepository: ProductRepository,
    private val skuRepository: SkuRepository,
    private val productEventRepository: ProductEventRepository,
    private val clock: Clock,
) {
    fun lock(productId: Long, expectedVersion: Long?): ProductSnapshot {
        val product = productRepository.lock(productId)
        if (product == null || product.isDeleted) {
            throw ProductNotFoundException()
        }
        if (expectedVersion != null && expectedVersion != product.version) {
            throw ProductVersionConflictException()
        }
        return ProductSnapshot(
            product = product,
            skus = skuRepository.lockByProduct(productId),
        )
    }

    fun save(before: ProductSnapshot, after: ProductSnapshot): ProductSnapshot {
        if (after == before) {
            return before
        }
        val now = clock.instant()
        val savedSkus = after.skus.map { sku -> saveSku(sku, before.sku(sku.id), now) }
        val savedProduct = productRepository.update(
            product = after.product,
            now = now,
        )
        val saved = ProductSnapshot(
            product = savedProduct,
            skus = savedSkus,
        )
        productEventRepository.record(
            event = eventOf(saved),
            occurredAt = now,
        )
        return saved
    }

    private fun saveSku(sku: Sku, beforeSku: Sku?, now: Instant): Sku {
        if (sku.id == Sku.NEW_ID) {
            return skuRepository.create(
                sku = sku,
                now = now,
            )
        }
        if (sku != beforeSku) {
            skuRepository.update(
                sku = sku,
                now = now,
            )
        }
        return sku
    }

    private fun eventOf(snapshot: ProductSnapshot): ProductEvent {
        if (snapshot.product.isDeleted) {
            return ProductEvent.Deleted(snapshot)
        }
        return ProductEvent.Updated(snapshot)
    }
}
