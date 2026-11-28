package com.daon.commerce.order.ordering.application

import com.daon.commerce.order.cart.application.port.CartRepository
import com.daon.commerce.order.common.application.PaymentPolicy
import com.daon.commerce.order.ordering.application.dto.PlaceOrderCommand
import com.daon.commerce.order.ordering.application.exception.CartEmptyException
import com.daon.commerce.order.ordering.application.exception.OutOfStockException
import com.daon.commerce.order.ordering.application.port.OrderRepository
import com.daon.commerce.order.ordering.domain.service.StockAvailabilityPolicy
import com.daon.commerce.order.product.application.port.ProductRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class PlaceOrderService(
    private val cartRepository: CartRepository,
    private val productRepository: ProductRepository,
    private val orderRepository: OrderRepository,
    private val orderExpiryHandler: OrderExpiryHandler,
    private val paymentPolicy: PaymentPolicy,
    private val clock: Clock,
) {
    @Transactional
    operator fun invoke(command: PlaceOrderCommand): Long {
        val userId = command.userId
        val cartLines = cartRepository.lockLines(userId)
        if (cartLines.isEmpty()) {
            throw CartEmptyException()
        }
        val now = clock.instant()
        val pendingOrderIds = orderRepository.lockPendingIds(userId)
        val returningQuantities = pendingOrderIds
            .flatMap { pendingOrderId -> orderRepository.activeUnits(pendingOrderId) }
            .groupingBy { unit -> unit.productId }
            .eachCount()
        val productIds = cartLines.map { line -> line.productId }
        val stock = productRepository.stockOf(productIds)
        val requestedQuantities = cartLines.associate { line -> line.productId to line.quantity }
        val fulfillable = StockAvailabilityPolicy.canFulfill(
            requested = requestedQuantities,
            stock = stock,
            returning = returningQuantities,
        )
        if (!fulfillable) {
            throw OutOfStockException()
        }
        productRepository.lockAll((returningQuantities.keys + productIds).toSortedSet())
        val products = productRepository.findAll(productIds).associateBy { product -> product.id }
        val confirmedLines = cartLines.map { line ->
            val product = products.getValue(line.productId)
            line.copy(
                name = product.name,
                price = product.price,
            )
        }
        val orderId = orderRepository.insert(
            userId = userId,
            total = confirmedLines.sumOf { line -> line.price * line.quantity },
            payDeadline = now.plus(paymentPolicy.payLimit),
            lines = confirmedLines,
            now = now,
        )
        pendingOrderIds.forEach { pendingOrderId ->
            orderExpiryHandler.expire(
                orderId = pendingOrderId,
                now = now,
                superseded = true,
            )
        }
        cartLines.forEach { line ->
            val decreased = productRepository.decreaseStock(
                productId = line.productId,
                quantity = line.quantity,
            )
            if (!decreased) {
                throw OutOfStockException()
            }
        }
        return orderId
    }
}
