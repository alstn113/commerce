package com.commerce.order.ordering.application

import com.commerce.order.ordering.application.dto.OrderLine
import com.commerce.order.ordering.application.exception.OutOfStockException
import com.commerce.order.ordering.domain.service.StockAvailabilityPolicy
import com.commerce.order.ordering.domain.service.StockAvailabilityPolicy.Availability
import com.commerce.order.product.application.ProductRepository
import com.commerce.order.product.application.SkuRepository
import com.commerce.order.product.application.exception.SkuUnavailableException
import com.commerce.order.product.domain.Sku
import org.springframework.stereotype.Component

@Component
class OrderLineHandler(private val skuRepository: SkuRepository, private val productRepository: ProductRepository) {
    fun checkStockBeforeLocking(requestedQuantities: Map<Long, Int>, stockFromPendingOrders: Map<Long, Int>) {
        requireFulfillable(
            requestedQuantities = requestedQuantities,
            skus = skuRepository.findAll(requestedQuantities.keys).associateBy { sku -> sku.id },
            stockFromPendingOrders = stockFromPendingOrders,
        )
    }

    fun lockSkusAndBuildOrderLines(
        requestedQuantities: Map<Long, Int>,
        stockFromPendingOrders: Map<Long, Int>,
    ): List<OrderLine> {
        val skuIdsToLock = (stockFromPendingOrders.keys + requestedQuantities.keys).toSortedSet()
        val lockedSkus = skuRepository
            .lockAll(skuIdsToLock)
            .associateBy { sku -> sku.id }
        requireFulfillable(
            requestedQuantities = requestedQuantities,
            skus = lockedSkus,
            stockFromPendingOrders = stockFromPendingOrders,
        )
        val productIds = requestedQuantities.keys.map { skuId -> lockedSkus.getValue(skuId).productId }
        val products = productRepository
            .findAll(productIds)
            .associateBy { product -> product.id }
        return requestedQuantities.map { (skuId, quantity) ->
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

    private fun requireFulfillable(
        requestedQuantities: Map<Long, Int>,
        skus: Map<Long, Sku>,
        stockFromPendingOrders: Map<Long, Int>,
    ) {
        val availability = StockAvailabilityPolicy.check(
            requested = requestedQuantities,
            skus = skus,
            returning = stockFromPendingOrders,
        )
        when (availability) {
            Availability.AVAILABLE -> return
            Availability.UNAVAILABLE -> throw SkuUnavailableException()
            Availability.OUT_OF_STOCK -> throw OutOfStockException()
        }
    }
}
