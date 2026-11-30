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
        requested: Map<Long, Int>,
        expectedPrices: Map<Long, Long>,
    ): Long {
        cartRepository.lockOwner(userId)
        val now = clock.instant()
        val pendingOrderIds = orderRepository.lockPendingIds(userId)
        val returningQuantities = pendingOrderIds
            .flatMap { pendingOrderId -> orderRepository.activeUnits(pendingOrderId) }
            .groupingBy { unit -> unit.skuId }
            .eachCount()
        orderLineHandler.checkAvailable(
            requested = requested,
            returning = returningQuantities,
        )
        val orderLines = orderLineHandler.lockAndConfirm(
            requested = requested,
            returning = returningQuantities,
        )
        if (orderLines.any { line -> line.price != expectedPrices[line.skuId] }) {
            throw PriceChangedException()
        }
        val orderId = orderRepository.insert(
            userId = userId,
            checkoutId = checkoutId,
            payDeadline = now.plus(paymentPolicy.payLimit),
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
