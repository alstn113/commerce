package com.commerce.order.checkout.application

import com.commerce.order.checkout.application.dto.PlaceCheckoutOrderCommand
import com.commerce.order.checkout.application.dto.PlacedCheckout
import com.commerce.order.checkout.application.exception.CheckoutAmountMismatchException
import com.commerce.order.checkout.application.exception.CheckoutExpiredException
import com.commerce.order.checkout.application.exception.CheckoutNotFoundException
import com.commerce.order.checkout.domain.Checkout
import com.commerce.order.ordering.application.OrderPlacementHandler
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Component
class CheckoutOrderHandler(
    private val checkoutRepository: CheckoutRepository,
    private val orderPlacementHandler: OrderPlacementHandler,
    private val clock: Clock,
) {
    @Transactional(propagation = Propagation.MANDATORY)
    fun place(command: PlaceCheckoutOrderCommand): PlacedCheckout {
        val checkout = checkoutRepository.lock(
            checkoutId = command.checkoutId,
            userId = command.userId,
        ) ?: throw CheckoutNotFoundException()
        if (checkout.isOrdered) {
            requireExpectedAmount(checkout, command)
            return PlacedCheckout(orderId = checkNotNull(checkout.orderId), userCouponId = checkout.userCouponId)
        }
        if (checkout.isExpiredAt(clock.instant())) {
            throw CheckoutExpiredException()
        }
        requireExpectedAmount(checkout, command)
        val orderId = orderPlacementHandler.place(
            userId = command.userId,
            checkoutId = checkout.id,
            requestedQuantities = checkout.items.associate { item -> item.skuId to item.quantity },
            quotedUnitPrices = checkout.items.associate { item -> item.skuId to item.unitPrice },
        )
        check(checkoutRepository.markOrdered(checkoutId = checkout.id, orderId = orderId)) {
            "checkout ${checkout.id} was ordered by another transaction"
        }
        return PlacedCheckout(orderId = orderId, userCouponId = checkout.userCouponId)
    }

    private fun requireExpectedAmount(checkout: Checkout, command: PlaceCheckoutOrderCommand) {
        if (checkout.payAmount != command.expectedAmount) {
            throw CheckoutAmountMismatchException()
        }
    }
}
