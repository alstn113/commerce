package com.commerce.order.checkout.application

import com.commerce.order.checkout.application.dto.PlaceCheckoutOrderCommand
import com.commerce.order.checkout.application.dto.PlaceCheckoutOrderResult
import com.commerce.order.payment.application.PaymentPreparationHandler
import com.commerce.order.payment.application.dto.PreparePaymentCommand
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate

@Service
class PlaceCheckoutOrderService(
    private val checkoutOrderHandler: CheckoutOrderHandler,
    private val paymentPreparationHandler: PaymentPreparationHandler,
    private val transactionTemplate: TransactionTemplate,
) {
    operator fun invoke(command: PlaceCheckoutOrderCommand): PlaceCheckoutOrderResult {
        val placed = checkNotNull(transactionTemplate.execute { checkoutOrderHandler.place(command) })
        val payResult = paymentPreparationHandler.prepare(
            PreparePaymentCommand(
                orderId = placed.orderId,
                userId = command.userId,
                userCouponId = placed.userCouponId,
            ),
        )
        return PlaceCheckoutOrderResult(orderId = placed.orderId, payResult = payResult)
    }
}
