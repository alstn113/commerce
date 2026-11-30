package com.commerce.order.ordering.application

import com.commerce.order.cart.application.CartRepository
import com.commerce.order.cart.application.exception.CartLimitExceededException
import com.commerce.order.cart.domain.CartLimits
import com.commerce.order.common.application.PaymentPolicy
import com.commerce.order.ordering.application.dto.PlaceOrderCommand
import com.commerce.order.ordering.application.exception.CartEmptyException
import com.commerce.order.ordering.application.exception.SelectedItemNotInCartException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class PlaceOrderService(
    private val cartRepository: CartRepository,
    private val orderRepository: OrderRepository,
    private val orderLineHandler: OrderLineHandler,
    private val orderExpiryHandler: OrderExpiryHandler,
    private val paymentPolicy: PaymentPolicy,
    private val clock: Clock,
) {
    @Transactional
    operator fun invoke(command: PlaceOrderCommand): Long {
        val userId = command.userId
        if (command.skuIds.isEmpty()) {
            throw CartEmptyException()
        }
        cartRepository.lockOwner(userId)
        val now = clock.instant()
        val pendingOrderIds = orderRepository.lockPendingIds(userId)
        val selectedEntries = cartRepository
            .lockEntries(userId)
            .filter { entry -> entry.skuId in command.skuIds }
        if (selectedEntries.size != command.skuIds.size) {
            throw SelectedItemNotInCartException()
        }
        if (!CartLimits.isWithin(selectedEntries.map { entry -> entry.quantity })) {
            throw CartLimitExceededException()
        }
        val returningQuantities = pendingOrderIds
            .flatMap { pendingOrderId -> orderRepository.activeUnits(pendingOrderId) }
            .groupingBy { unit -> unit.skuId }
            .eachCount()
        val requestedQuantities = selectedEntries.associate { entry -> entry.skuId to entry.quantity }
        orderLineHandler.checkAvailable(
            requested = requestedQuantities,
            returning = returningQuantities,
        )
        val orderLines = orderLineHandler.lockAndConfirm(
            requested = requestedQuantities,
            returning = returningQuantities,
        )
        val orderId = orderRepository.insert(
            userId = userId,
            total = orderLines.sumOf { line -> line.price * line.quantity },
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
