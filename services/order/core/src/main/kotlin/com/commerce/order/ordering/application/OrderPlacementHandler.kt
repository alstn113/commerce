package com.commerce.order.ordering.application

import com.commerce.order.cart.application.CartRepository
import com.commerce.order.common.application.PaymentPolicy
import com.commerce.order.ordering.application.exception.PriceChangedException
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Component
class OrderPlacementHandler(
    private val cartRepository: CartRepository,
    private val orderRepository: OrderRepository,
    private val orderLineHandler: OrderLineHandler,
    private val orderExpiryHandler: OrderExpiryHandler,
    private val paymentPolicy: PaymentPolicy,
    private val clock: Clock,
) {
    @Transactional(propagation = Propagation.MANDATORY)
    fun place(
        userId: Long,
        checkoutId: Long,
        requestedQuantities: Map<Long, Int>,
        quotedUnitPrices: Map<Long, Long>,
    ): Long {
        cartRepository.lockOwner(userId)
        val pendingOrderIds = orderRepository.lockPendingIds(userId)
        val stockFromPendingOrders = pendingOrderIds
            .flatMap { pendingOrderId -> orderRepository.activeItemUnits(pendingOrderId) }
            .groupingBy { unit -> unit.skuId }
            .eachCount()
        orderLineHandler.checkStockBeforeLocking(
            requestedQuantities = requestedQuantities,
            stockFromPendingOrders = stockFromPendingOrders,
        )
        val orderLines = orderLineHandler.lockSkusAndBuildOrderLines(
            requestedQuantities = requestedQuantities,
            stockFromPendingOrders = stockFromPendingOrders,
        )
        if (orderLines.any { line -> line.price != quotedUnitPrices[line.skuId] }) {
            throw PriceChangedException()
        }
        val now = clock.instant()
        val reservationDeadline = now.plus(paymentPolicy.reservationLimit)
        val orderId = orderRepository.insert(
            userId = userId,
            checkoutId = checkoutId,
            paymentStartDeadline = minOf(now.plus(paymentPolicy.payLimit), reservationDeadline),
            reservationDeadline = reservationDeadline,
            lines = orderLines,
            now = now,
        )
        pendingOrderIds.forEach { pendingOrderId ->
            orderExpiryHandler.expire(
                orderId = pendingOrderId,
                now = now,
                superseded = true,
            )
        }
        orderLineHandler.decreaseStock(orderLines)
        return orderId
    }
}
