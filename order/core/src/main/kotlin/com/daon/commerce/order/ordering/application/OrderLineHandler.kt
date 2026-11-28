package com.daon.commerce.order.ordering.application

import com.daon.commerce.order.ordering.application.dto.OrderLine
import com.daon.commerce.order.ordering.application.exception.OutOfStockException
import com.daon.commerce.order.ordering.domain.service.StockAvailabilityPolicy
import com.daon.commerce.order.ordering.domain.service.StockAvailabilityPolicy.Availability
import com.daon.commerce.order.product.application.exception.SkuUnavailableException
import com.daon.commerce.order.product.application.port.ProductRepository
import com.daon.commerce.order.product.application.port.SkuRepository
import com.daon.commerce.order.product.domain.Sku
import org.springframework.stereotype.Component

@Component
class OrderLineHandler(private val skuRepository: SkuRepository, private val productRepository: ProductRepository) {
    fun checkAvailable(requested: Map<Long, Int>, returning: Map<Long, Int>) {
        requireFulfillable(
            requested = requested,
            skus = skuRepository.findAll(requested.keys).associateBy { sku -> sku.id },
            returning = returning,
        )
    }

    fun lockAndConfirm(requested: Map<Long, Int>, returning: Map<Long, Int>): List<OrderLine> {
        val lockedSkus = skuRepository
            .lockAll((returning.keys + requested.keys).toSortedSet())
            .associateBy { sku -> sku.id }
        requireFulfillable(
            requested = requested,
            skus = lockedSkus,
            returning = returning,
        )
        val products = productRepository
            .findAll(requested.keys.map { skuId -> lockedSkus.getValue(skuId).productId })
            .associateBy { product -> product.id }
        return requested.map { (skuId, quantity) ->
            val sku = lockedSkus.getValue(skuId)
            val product = products.getValue(sku.productId)
            OrderLine(
                skuId = sku.id,
                productId = sku.productId,
                name = product.name,
                optionSummary = sku.optionSummary(product.optionNames),
                price = sku.price,
                quantity = quantity,
            )
        }
    }

    fun decreaseStock(lines: List<OrderLine>) {
        lines.forEach { line ->
            val decreased = skuRepository.decreaseStock(
                skuId = line.skuId,
                quantity = line.quantity,
            )
            if (!decreased) {
                throw OutOfStockException()
            }
        }
    }

    private fun requireFulfillable(requested: Map<Long, Int>, skus: Map<Long, Sku>, returning: Map<Long, Int>) {
        val availability = StockAvailabilityPolicy.check(
            requested = requested,
            skus = skus,
            returning = returning,
        )
        when (availability) {
            Availability.AVAILABLE -> return
            Availability.UNAVAILABLE -> throw SkuUnavailableException()
            Availability.OUT_OF_STOCK -> throw OutOfStockException()
        }
    }
}
