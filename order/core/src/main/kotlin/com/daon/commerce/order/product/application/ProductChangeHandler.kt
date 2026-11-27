package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.exception.ProductNotFoundException
import com.daon.commerce.order.product.application.exception.ProductVersionConflictException
import com.daon.commerce.order.product.application.port.ProductEventRepository
import com.daon.commerce.order.product.application.port.ProductRepository
import com.daon.commerce.order.product.domain.Product
import com.daon.commerce.order.product.domain.ProductChange
import com.daon.commerce.order.product.domain.event.ProductEvent
import org.springframework.stereotype.Component
import java.time.Clock

@Component
class ProductChangeHandler(
    private val productRepository: ProductRepository,
    private val productEventRepository: ProductEventRepository,
    private val clock: Clock,
) {
    fun change(
        productId: Long,
        expectedVersion: Long?,
        change: ProductChange,
    ): Product {
        val current = productRepository.lock(productId)
        if (current == null || current.isDeleted) {
            throw ProductNotFoundException()
        }
        if (expectedVersion != null && expectedVersion != current.version) {
            throw ProductVersionConflictException()
        }
        val changed = current.change(change)
        if (changed == current) {
            return current
        }
        val now = clock.instant()
        val saved = productRepository.update(
            product = changed,
            now = now,
        )
        productEventRepository.record(
            event = eventOf(saved),
            occurredAt = now,
        )
        return saved
    }

    private fun eventOf(product: Product): ProductEvent {
        if (product.isDeleted) {
            return ProductEvent.Deleted(product)
        }
        return ProductEvent.Updated(product)
    }
}
